package br.com.lumenet.check;

import java.time.Instant;
import java.util.UUID;

import br.com.lumenet.device.DeviceNotFoundException;
import br.com.lumenet.device.DeviceRepository;
import br.com.lumenet.query.QueryValidationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CheckHistoryService {

    private static final int MAX_PAGE_SIZE = 1000;

    private final DeviceRepository deviceRepository;
    private final CheckResultRepository checkResultRepository;

    public CheckHistoryService(
            DeviceRepository deviceRepository,
            CheckResultRepository checkResultRepository
    ) {
        this.deviceRepository = deviceRepository;
        this.checkResultRepository = checkResultRepository;
    }

    @Transactional(readOnly = true)
    public PagedCheckResultResponse list(
            @NonNull UUID deviceId,
            Instant from,
            Instant to,
            int page,
            int size
    ) {
        Page<CheckResult> results = findResults(deviceId, from, to, page, size);
        return new PagedCheckResultResponse(
                results.getContent().stream().map(CheckResultResponse::from).toList(),
                results.getTotalElements(),
                results.hasNext() ? results.getNumber() + 1 : null
        );
    }

    @Transactional(readOnly = true)
    public PagedCheckResultV2Response listV2(
            @NonNull UUID deviceId,
            Instant from,
            Instant to,
            int page,
            int size
    ) {
        Page<CheckResult> results = findResults(deviceId, from, to, page, size);
        return new PagedCheckResultV2Response(
                results.getContent().stream().map(CheckResultV2Response::from).toList(),
                results.getTotalElements(),
                results.hasNext() ? results.getNumber() + 1 : null
        );
    }

    private Page<CheckResult> findResults(
            UUID deviceId,
            Instant from,
            Instant to,
            int page,
            int size
    ) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new QueryValidationException(
                    "O período deve informar início e fim, com início anterior ou igual ao fim"
            );
        }
        validatePagination(page, size);
        if (!deviceRepository.existsById(deviceId)) {
            throw new DeviceNotFoundException(deviceId);
        }

        return checkResultRepository.findByDevice_IdAndCheckedAtUtcBetween(
                        deviceId,
                        from,
                        to,
                        PageRequest.of(
                                page,
                                size,
                                Sort.by(
                                        Sort.Order.desc("checkedAtUtc"),
                                        Sort.Order.desc("id")
                                )
                        )
                );
    }

    private void validatePagination(int page, int size) {
        if (page < 0) {
            throw new QueryValidationException("A página deve ser maior ou igual a zero");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new QueryValidationException(
                    "O tamanho da página deve estar entre 1 e " + MAX_PAGE_SIZE
            );
        }
    }
}
