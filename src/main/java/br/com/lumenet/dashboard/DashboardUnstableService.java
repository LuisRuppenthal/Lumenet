package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.List;

import br.com.lumenet.incident.DeviceIncidentStatistics;
import br.com.lumenet.incident.IncidentRepository;
import br.com.lumenet.query.QueryValidationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardUnstableService {

    private static final int RESULT_LIMIT = 5;

    private final IncidentRepository incidentRepository;

    public DashboardUnstableService(IncidentRepository incidentRepository) {
        this.incidentRepository = incidentRepository;
    }

    @Transactional(readOnly = true)
    public List<DeviceInstabilityResponse> mostUnstable(Instant from, Instant to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new QueryValidationException(
                    "O período deve informar início e fim, com início anterior ou igual ao fim"
            );
        }

        return incidentRepository.findMostUnstableBetween(
                        from,
                        to,
                        PageRequest.of(0, RESULT_LIMIT)
                ).stream()
                .map(this::toResponse)
                .toList();
    }

    private DeviceInstabilityResponse toResponse(DeviceIncidentStatistics statistics) {
        return new DeviceInstabilityResponse(
                statistics.getDeviceId(),
                statistics.getDeviceName(),
                statistics.getIncidentCount()
        );
    }
}
