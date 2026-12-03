package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard/unstable")
public class DashboardUnstableController {

    private final DashboardUnstableService dashboardUnstableService;

    public DashboardUnstableController(DashboardUnstableService dashboardUnstableService) {
        this.dashboardUnstableService = dashboardUnstableService;
    }

    @GetMapping
    public List<DeviceInstabilityResponse> mostUnstable(
            @RequestParam Instant from,
            @RequestParam Instant to
    ) {
        return dashboardUnstableService.mostUnstable(from, to);
    }
}
