package br.com.lumenet.check;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import br.com.lumenet.device.CheckType;
import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceRepository;
import br.com.lumenet.incident.IncidentService;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.NonNull;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CheckScheduler {

    private final DeviceRepository deviceRepository;
    private final TcpChecker tcpChecker;
    private final HttpChecker httpChecker;
    private final IcmpChecker icmpChecker;
    private final CheckResultRepository checkResultRepository;
    private final IncidentService incidentService;
    private final Clock clock;
    private final ExecutorService executor;
    private final Map<UUID, Instant> lastStartedAt = new ConcurrentHashMap<>();
    private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();

    @Autowired
    public CheckScheduler(
            DeviceRepository deviceRepository,
            TcpChecker tcpChecker,
            HttpChecker httpChecker,
            IcmpChecker icmpChecker,
            CheckResultRepository checkResultRepository,
            IncidentService incidentService
    ) {
        this(
                deviceRepository,
                tcpChecker,
                httpChecker,
                icmpChecker,
                checkResultRepository,
                incidentService,
                Clock.systemUTC(),
                Executors.newVirtualThreadPerTaskExecutor()
        );
    }

    CheckScheduler(
            DeviceRepository deviceRepository,
            TcpChecker tcpChecker,
            HttpChecker httpChecker,
            IcmpChecker icmpChecker,
            CheckResultRepository checkResultRepository,
            IncidentService incidentService,
            Clock clock,
            ExecutorService executor
    ) {
        this.deviceRepository = deviceRepository;
        this.tcpChecker = tcpChecker;
        this.httpChecker = httpChecker;
        this.icmpChecker = icmpChecker;
        this.checkResultRepository = checkResultRepository;
        this.incidentService = incidentService;
        this.clock = clock;
        this.executor = executor;
    }

    @Scheduled(fixedDelayString = "${lumenet.check.poll-milliseconds:1000}")
    public void runScheduledChecks() {
        List<Device> devices = deviceRepository.findAll();
        for (Device device : devices) {
            if (!device.isEnabled()) {
                continue;
            }
            scheduleIfDue(device);
        }
    }

    void scheduleIfDue(Device device) {
        UUID deviceId = device.getId();
        if (deviceId == null || !inFlight.add(deviceId)) {
            return;
        }

        Instant now = clock.instant();
        synchronized (lastStartedAt) {
            Instant previousStart = lastStartedAt.get(deviceId);
            if (previousStart != null
                    && now.minusSeconds(device.getIntervalSeconds()).isBefore(previousStart)) {
                inFlight.remove(deviceId);
                return;
            }
            lastStartedAt.put(deviceId, now);
        }

        executor.submit(() -> execute(deviceId, now));
    }

    private void execute(@NonNull UUID deviceId, Instant startedAt) {
        try {
            Device current = deviceRepository.findById(deviceId).orElse(null);
            if (current == null || !current.isEnabled()) {
                return;
            }

            TcpCheckOutcome outcome = switch (current.getCheckType()) {
                case TCP -> tcpChecker.check(current);
                case HTTP -> httpChecker.check(current);
                case ICMP -> icmpChecker.check(current);
            };

            if (!deviceRepository.findById(deviceId)
                    .map(device -> device.isEnabled())
                    .orElse(false)) {
                return;
            }

            consumeOutcome(current, outcome, startedAt);
        } finally {
            inFlight.remove(deviceId);
        }
    }

    protected void consumeOutcome(Device device, TcpCheckOutcome outcome, Instant startedAt) {
        checkResultRepository.save(new CheckResult(
                device,
                startedAt,
                outcome.success(),
                outcome.latencyMs(),
                outcome.errorMessage()
        ));
        incidentService.processCheckOutcome(device.getId(), outcome.success());
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
