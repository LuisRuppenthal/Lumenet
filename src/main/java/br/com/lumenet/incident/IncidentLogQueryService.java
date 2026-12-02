package br.com.lumenet.incident;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import br.com.lumenet.log.LogEvent;
import br.com.lumenet.log.LogEventRepository;
import br.com.lumenet.log.LogEventResponse;
import br.com.lumenet.log.PagedLogEventResponse;
import br.com.lumenet.query.QueryValidationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IncidentLogQueryService {

    private static final int MAX_WINDOW_MINUTES = 60;
    private static final int MAX_PAGE_SIZE = 1000;

    private final IncidentRepository incidentRepository;
    private final LogEventRepository logEventRepository;

    public IncidentLogQueryService(
            IncidentRepository incidentRepository,
            LogEventRepository logEventRepository
    ) {
        this.incidentRepository = incidentRepository;
        this.logEventRepository = logEventRepository;
    }

    @Transactional(readOnly = true)
    public PagedLogEventResponse list(
            @NonNull UUID incidentId,
            int window,
            int page,
            int size
    ) {
        if (window < 1 || window > MAX_WINDOW_MINUTES) {
            throw new QueryValidationException(
                    "A janela deve estar entre 1 e " + MAX_WINDOW_MINUTES + " minutos"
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

        Incident incident = incidentRepository.findById(incidentId)
                .orElseThrow(() -> new IncidentNotFoundException(incidentId));
        Instant from = incident.getOpenedAtUtc().minus(window, ChronoUnit.MINUTES);
        Instant windowEnd = incident.getClosedAtUtc() == null
                ? Instant.now()
                : incident.getClosedAtUtc();
        Instant to = windowEnd.plus(window, ChronoUnit.MINUTES);

        Page<LogEvent> results = logEventRepository.findByEventTimeUtcBetween(
                from,
                to,
                PageRequest.of(
                        page,
                        size,
                        Sort.by(
                                Sort.Order.desc("eventTimeUtc"),
                                Sort.Order.desc("id")
                        )
                )
        );
        return new PagedLogEventResponse(
                results.getContent().stream().map(LogEventResponse::from).toList(),
                results.getTotalElements(),
                results.hasNext() ? results.getNumber() + 1 : null
        );
    }
}
