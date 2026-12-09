package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.Map;

import br.com.lumenet.device.DeviceCidrResolver;
import br.com.lumenet.incident.IncidentDenialStatistics;
import br.com.lumenet.incident.IncidentRepository;
import br.com.lumenet.query.QueryValidationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardIncidentDenialsService {

    private static final int DEFAULT_PAGE_SIZE = 100;
    private static final int MAX_PAGE_SIZE = 1000;

    private final IncidentRepository incidentRepository;
    private final DeviceCidrResolver deviceCidrResolver;

    public DashboardIncidentDenialsService(
            IncidentRepository incidentRepository,
            DeviceCidrResolver deviceCidrResolver
    ) {
        this.incidentRepository = incidentRepository;
        this.deviceCidrResolver = deviceCidrResolver;
    }

    @Transactional(readOnly = true)
    public PagedIncidentDenialResponse list(Instant from, Instant to, int page, int size) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new QueryValidationException(
                    "O período deve informar início e fim, com início anterior ou igual ao fim"
            );
        }
        if (page < 0) {
            throw new QueryValidationException("A página deve ser maior ou igual a zero");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new QueryValidationException(
                    "O tamanho da página deve estar entre 1 e " + MAX_PAGE_SIZE
            );
        }

        Page<IncidentDenialStatistics> results = incidentRepository.findIncidentDenialsBetween(
                from,
                to,
                PageRequest.of(page, size)
        );
        Map<String, String> cidrs = deviceCidrResolver.resolveCidrs(
                results.getContent().stream()
                        .map(IncidentDenialStatistics::getDeviceHost)
                        .toList()
        );
        return new PagedIncidentDenialResponse(
                results.getContent().stream()
                        .map(item -> toResponse(
                                item,
                                cidrs.get(item.getDeviceHost())
                        ))
                        .toList(),
                results.getTotalElements(),
                results.hasNext() ? results.getNumber() + 1 : null
        );
    }

    private IncidentDenialResponse toResponse(
            IncidentDenialStatistics statistics,
            String cidr
    ) {
        return new IncidentDenialResponse(
                statistics.getIncidentId(),
                statistics.getDeviceId(),
                statistics.getDeviceName(),
                cidr,
                statistics.getOpenedAtUtc(),
                statistics.getDenialCount()
        );
    }
}
