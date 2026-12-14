package br.com.lumenet.incident;

import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.lumenet.check.CheckOutcome;
import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceNotFoundException;
import br.com.lumenet.device.DeviceRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IncidentService {

    private static final int FAILURE_THRESHOLD = 3;

    private final DeviceRepository deviceRepository;
    private final IncidentRepository incidentRepository;
    private final Clock clock;

    @Autowired
    public IncidentService(
            DeviceRepository deviceRepository,
            IncidentRepository incidentRepository
    ) {
        this(deviceRepository, incidentRepository, Clock.systemUTC());
    }

    IncidentService(
            DeviceRepository deviceRepository,
            IncidentRepository incidentRepository,
            Clock clock
    ) {
        this.deviceRepository = deviceRepository;
        this.incidentRepository = incidentRepository;
        this.clock = clock;
    }

    @Transactional
    public void processCheckOutcome(UUID deviceId, CheckOutcome outcome) {
        Objects.requireNonNull(outcome, "O resultado da verificação é obrigatório");
        Device device = lockDevice(deviceId);
        if (!device.isEnabled()) {
            return;
        }

        if (outcome == CheckOutcome.INDETERMINATE) {
            device.resetConsecutiveFailures();
            return;
        }

        boolean success = outcome == CheckOutcome.CONFIRMED_SUCCESS;
        device.recordCheckResult(success);
        if (success) {
            closeOpenIncidentIfPresent(deviceId);
            return;
        }

        if (device.getConsecutiveFailures() >= FAILURE_THRESHOLD
                && findOpenIncident(deviceId).isEmpty()) {
            incidentRepository.save(new Incident(device, clock.instant()));
        }
    }

    @Transactional
    public void closeOpenIncident(UUID deviceId) {
        lockDevice(deviceId);
        closeOpenIncidentIfPresent(deviceId);
    }

    private void closeOpenIncidentIfPresent(UUID deviceId) {
        findOpenIncident(deviceId).ifPresent(incident -> {
            incident.close(clock.instant());
            incidentRepository.save(incident);
        });
    }

    private Optional<Incident> findOpenIncident(UUID deviceId) {
        return incidentRepository.findFirstByDevice_IdAndStatusOrderByOpenedAtUtcDesc(
                deviceId,
                IncidentStatus.OPEN
        );
    }

    private Device lockDevice(UUID deviceId) {
        return deviceRepository.findByIdForUpdate(deviceId)
                .orElseThrow(() -> new DeviceNotFoundException(deviceId));
    }
}
