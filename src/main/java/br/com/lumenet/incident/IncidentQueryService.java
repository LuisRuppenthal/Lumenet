package br.com.lumenet.incident;

import br.com.lumenet.query.QueryValidationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IncidentQueryService {

    private static final int MAX_PAGE_SIZE = 1000;

    private final IncidentRepository incidentRepository;

    public IncidentQueryService(IncidentRepository incidentRepository) {
        this.incidentRepository = incidentRepository;
    }

    @Transactional(readOnly = true)
    public PagedIncidentResponse list(IncidentStatus status, int page, int size) {
        if (status == null) {
            throw new QueryValidationException("A situação do incidente é obrigatória");
        }
        if (page < 0) {
            throw new QueryValidationException("A página deve ser maior ou igual a zero");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new QueryValidationException(
                    "O tamanho da página deve estar entre 1 e " + MAX_PAGE_SIZE
            );
        }

        Page<Incident> results = incidentRepository.findByStatus(
                status,
                PageRequest.of(
                        page,
                        size,
                        Sort.by(
                                Sort.Order.desc("openedAtUtc"),
                                Sort.Order.desc("id")
                        )
                )
        );
        return new PagedIncidentResponse(
                results.getContent().stream().map(IncidentResponse::from).toList(),
                results.getTotalElements(),
                results.hasNext() ? results.getNumber() + 1 : null
        );
    }
}
