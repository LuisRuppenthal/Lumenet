package br.com.lumenet.dashboard;

import java.time.Instant;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard/incident-denials")
public class DashboardIncidentDenialsController {

    private final DashboardIncidentDenialsService dashboardIncidentDenialsService;

    public DashboardIncidentDenialsController(
            DashboardIncidentDenialsService dashboardIncidentDenialsService
    ) {
        this.dashboardIncidentDenialsService = dashboardIncidentDenialsService;
    }

    @GetMapping
    public PagedIncidentDenialResponse list(
            @RequestParam Instant from,
            @RequestParam Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size
    ) {
        return dashboardIncidentDenialsService.list(from, to, page, size);
    }
}
