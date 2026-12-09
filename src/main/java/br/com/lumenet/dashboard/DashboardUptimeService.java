package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import br.com.lumenet.check.CheckResultRepository;
import br.com.lumenet.check.DeviceCheckStatistics;
import br.com.lumenet.device.DeviceCidrResolver;
import br.com.lumenet.query.QueryValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardUptimeService {

    private final CheckResultRepository checkResultRepository;
    private final DeviceCidrResolver deviceCidrResolver;

    public DashboardUptimeService(
            CheckResultRepository checkResultRepository,
            DeviceCidrResolver deviceCidrResolver
    ) {
        this.checkResultRepository = checkResultRepository;
        this.deviceCidrResolver = deviceCidrResolver;
    }

    @Transactional(readOnly = true)
    public List<DeviceAvailabilityResponse> availability(Instant from, Instant to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new QueryValidationException(
                    "O período deve informar início e fim, com início anterior ou igual ao fim"
            );
        }

        List<DeviceCheckStatistics> statistics =
                checkResultRepository.findAvailabilityBetween(from, to);
        Map<String, String> cidrs = deviceCidrResolver.resolveCidrs(
                statistics.stream().map(DeviceCheckStatistics::getDeviceHost).toList()
        );
        return statistics.stream()
                .map(item -> toResponse(item, cidrs.get(item.getDeviceHost())))
                .toList();
    }

    private DeviceAvailabilityResponse toResponse(
            DeviceCheckStatistics statistics,
            String cidr
    ) {
        Long totalChecks = statistics.getTotalChecks();
        Double availabilityPercent = totalChecks == 0
                ? null
                : statistics.getSuccessfulChecks() * 100.0 / totalChecks;
        return new DeviceAvailabilityResponse(
                statistics.getDeviceId(),
                statistics.getDeviceName(),
                cidr,
                availabilityPercent
        );
    }
}
