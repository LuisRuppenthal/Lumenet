package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.List;

import br.com.lumenet.check.CheckResultRepository;
import br.com.lumenet.check.DeviceCheckStatistics;
import br.com.lumenet.query.QueryValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardUptimeService {

    private final CheckResultRepository checkResultRepository;

    public DashboardUptimeService(CheckResultRepository checkResultRepository) {
        this.checkResultRepository = checkResultRepository;
    }

    @Transactional(readOnly = true)
    public List<DeviceAvailabilityResponse> availability(Instant from, Instant to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new QueryValidationException(
                    "O período deve informar início e fim, com início anterior ou igual ao fim"
            );
        }

        return checkResultRepository.findAvailabilityBetween(from, to).stream()
                .map(this::toResponse)
                .toList();
    }

    private DeviceAvailabilityResponse toResponse(DeviceCheckStatistics statistics) {
        Long totalChecks = statistics.getTotalChecks();
        Double availabilityPercent = totalChecks == 0
                ? null
                : statistics.getSuccessfulChecks() * 100.0 / totalChecks;
        return new DeviceAvailabilityResponse(
                statistics.getDeviceId(),
                statistics.getDeviceName(),
                availabilityPercent
        );
    }
}
