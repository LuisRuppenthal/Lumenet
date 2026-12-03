package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard/uptime")
public class DashboardUptimeController {

    private final DashboardUptimeService dashboardUptimeService;

    public DashboardUptimeController(DashboardUptimeService dashboardUptimeService) {
        this.dashboardUptimeService = dashboardUptimeService;
    }

    @GetMapping
    public List<DeviceAvailabilityResponse> availability(
            @RequestParam Instant from,
            @RequestParam Instant to
    ) {
        return dashboardUptimeService.availability(from, to);
    }
}
