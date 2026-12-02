package br.com.lumenet.incident;

import java.util.UUID;

import br.com.lumenet.log.PagedLogEventResponse;
import org.springframework.lang.NonNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/incidents")
public class IncidentController {

    private final IncidentQueryService incidentQueryService;
    private final IncidentLogQueryService incidentLogQueryService;

    public IncidentController(
            IncidentQueryService incidentQueryService,
            IncidentLogQueryService incidentLogQueryService
    ) {
        this.incidentQueryService = incidentQueryService;
        this.incidentLogQueryService = incidentLogQueryService;
    }

    @GetMapping
    public PagedIncidentResponse list(
            @RequestParam IncidentStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size
    ) {
        return incidentQueryService.list(status, page, size);
    }

    @GetMapping("/{id}/logs")
    public PagedLogEventResponse logs(
            @PathVariable @NonNull UUID id,
            @RequestParam(defaultValue = "5") int window,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size
    ) {
        return incidentLogQueryService.list(id, window, page, size);
    }
}
