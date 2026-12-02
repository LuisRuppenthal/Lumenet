package br.com.lumenet.log;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import br.com.lumenet.query.QueryValidationException;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LogQueryService {

    private static final int MAX_PAGE_SIZE = 1000;

    private final LogEventRepository logEventRepository;

    public LogQueryService(LogEventRepository logEventRepository) {
        this.logEventRepository = logEventRepository;
    }

    @Transactional(readOnly = true)
    public PagedLogEventResponse list(
            String sourceHost,
            LogAction action,
            Integer dstPort,
            Instant from,
            Instant to,
            int page,
            int size
    ) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new QueryValidationException(
                    "O início do período deve ser anterior ou igual ao fim"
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
        if (sourceHost != null && sourceHost.isBlank()) {
            throw new QueryValidationException("A origem não pode estar vazia");
        }
        if (dstPort != null && (dstPort < 1 || dstPort > 65535)) {
            throw new QueryValidationException(
                    "A porta de destino deve estar entre 1 e 65535"
            );
        }

        Specification<LogEvent> filters = (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (sourceHost != null) {
                predicates.add(criteriaBuilder.equal(root.get("sourceHost"), sourceHost));
            }
            if (action != null) {
                predicates.add(criteriaBuilder.equal(root.get("action"), action));
            }
            if (dstPort != null) {
                predicates.add(criteriaBuilder.equal(root.get("dstPort"), dstPort));
            }
            if (from != null) {
                predicates.add(criteriaBuilder.greaterThanOrEqualTo(
                        root.<Instant>get("eventTimeUtc"),
                        from
                ));
            }
            if (to != null) {
                predicates.add(criteriaBuilder.lessThanOrEqualTo(
                        root.<Instant>get("eventTimeUtc"),
                        to
                ));
            }
            return criteriaBuilder.and(predicates.toArray(Predicate[]::new));
        };

        Page<LogEvent> results = logEventRepository.findAll(
                filters,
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
