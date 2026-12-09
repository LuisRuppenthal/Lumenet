package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import br.com.lumenet.incident.DeviceIncidentStatistics;
import br.com.lumenet.incident.IncidentRepository;
import br.com.lumenet.device.DeviceCidrResolver;
import br.com.lumenet.query.QueryValidationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardUnstableService {

    private static final int RESULT_LIMIT = 5;

    private final IncidentRepository incidentRepository;
    private final DeviceCidrResolver deviceCidrResolver;

    public DashboardUnstableService(
            IncidentRepository incidentRepository,
            DeviceCidrResolver deviceCidrResolver
    ) {
        this.incidentRepository = incidentRepository;
        this.deviceCidrResolver = deviceCidrResolver;
    }

    @Transactional(readOnly = true)
    public List<DeviceInstabilityResponse> mostUnstable(Instant from, Instant to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new QueryValidationException(
                    "O período deve informar início e fim, com início anterior ou igual ao fim"
            );
        }

        List<DeviceIncidentStatistics> statistics = incidentRepository.findMostUnstableBetween(
                        from,
                        to,
                        PageRequest.of(0, RESULT_LIMIT)
                );
        Map<String, String> cidrs = deviceCidrResolver.resolveCidrs(
                statistics.stream().map(DeviceIncidentStatistics::getDeviceHost).toList()
        );
        return statistics.stream()
                .map(item -> toResponse(item, cidrs.get(item.getDeviceHost())))
                .toList();
    }

    private DeviceInstabilityResponse toResponse(
            DeviceIncidentStatistics statistics,
            String cidr
    ) {
        return new DeviceInstabilityResponse(
                statistics.getDeviceId(),
                statistics.getDeviceName(),
                cidr,
                statistics.getIncidentCount()
        );
    }
}
