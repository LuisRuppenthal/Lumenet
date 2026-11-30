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
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CheckScheduler {

    private final DeviceRepository deviceRepository;
    private final TcpChecker tcpChecker;
    private final HttpChecker httpChecker;
    private final CheckResultRepository checkResultRepository;
    private final Clock clock;
    private final ExecutorService executor;
    private final Map<UUID, Instant> lastStartedAt = new ConcurrentHashMap<>();
    private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();

    @Autowired
    public CheckScheduler(
            DeviceRepository deviceRepository,
            TcpChecker tcpChecker,
            HttpChecker httpChecker,
            CheckResultRepository checkResultRepository
    ) {
        this(
                deviceRepository,
                tcpChecker,
                httpChecker,
                checkResultRepository,
                Clock.systemUTC(),
                Executors.newVirtualThreadPerTaskExecutor()
        );
    }

    CheckScheduler(
            DeviceRepository deviceRepository,
            TcpChecker tcpChecker,
            HttpChecker httpChecker,
            Clock clock,
            ExecutorService executor
    ) {
        this(
                deviceRepository,
                tcpChecker,
                httpChecker,
                null,
                clock,
                executor
        );
    }

    CheckScheduler(
            DeviceRepository deviceRepository,
            TcpChecker tcpChecker,
            HttpChecker httpChecker,
            CheckResultRepository checkResultRepository,
            Clock clock,
            ExecutorService executor
    ) {
        this.deviceRepository = deviceRepository;
        this.tcpChecker = tcpChecker;
        this.httpChecker = httpChecker;
        this.checkResultRepository = checkResultRepository;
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

        executor.submit(() -> execute(deviceId));
    }

    private void execute(UUID deviceId) {
        try {
            Device current = deviceRepository.findById(deviceId).orElse(null);
            if (current == null || !current.isEnabled()) {
                return;
            }

            TcpCheckOutcome outcome = current.getCheckType() == CheckType.HTTP
                    ? httpChecker.check(current)
                    : tcpChecker.check(current);

            if (!deviceRepository.findById(deviceId)
                    .map(Device::isEnabled)
                    .orElse(false)) {
                return;
            }

            consumeOutcome(current, outcome);
        } finally {
            inFlight.remove(deviceId);
        }
    }

    protected void consumeOutcome(Device device, TcpCheckOutcome outcome) {
        if (checkResultRepository == null) {
            return;
        }
        checkResultRepository.save(new CheckResult(
                device,
                clock.instant(),
                outcome.success(),
                outcome.latencyMs(),
                outcome.errorMessage()
        ));
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
