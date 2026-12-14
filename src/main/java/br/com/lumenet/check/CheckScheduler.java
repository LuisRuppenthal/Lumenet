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

import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.NonNull;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CheckScheduler {

    private static final Logger LOGGER = LoggerFactory.getLogger(CheckScheduler.class);

    private final DeviceRepository deviceRepository;
    private final TcpChecker tcpChecker;
    private final HttpChecker httpChecker;
    private final IcmpChecker icmpChecker;
    private final CheckRecordingService checkRecordingService;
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
            CheckRecordingService checkRecordingService
    ) {
        this(
                deviceRepository,
                tcpChecker,
                httpChecker,
                icmpChecker,
                checkRecordingService,
                Clock.systemUTC(),
                Executors.newVirtualThreadPerTaskExecutor()
        );
    }

    CheckScheduler(
            DeviceRepository deviceRepository,
            TcpChecker tcpChecker,
            HttpChecker httpChecker,
            IcmpChecker icmpChecker,
            CheckRecordingService checkRecordingService,
            Clock clock,
            ExecutorService executor
    ) {
        this.deviceRepository = deviceRepository;
        this.tcpChecker = tcpChecker;
        this.httpChecker = httpChecker;
        this.icmpChecker = icmpChecker;
        this.checkRecordingService = checkRecordingService;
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

            TcpCheckOutcome outcome = check(current);
            if (!deviceRepository.findById(deviceId)
                    .map(device -> device.isEnabled())
                    .orElse(false)) {
                return;
            }

            consumeOutcome(current, outcome, startedAt);
        } catch (RuntimeException exception) {
            LOGGER.error("Não foi possível concluir a verificação do dispositivo {}", deviceId, exception);
        } finally {
            inFlight.remove(deviceId);
        }
    }

    private TcpCheckOutcome check(Device device) {
        return switch (device.getCheckType()) {
            case TCP -> tcpChecker.check(device);
            case HTTP -> httpChecker.check(device);
            case ICMP -> icmpChecker.check(device);
        };
    }

    protected void consumeOutcome(Device device, TcpCheckOutcome outcome, Instant startedAt) {
        checkRecordingService.record(device, startedAt, outcome, clock.instant());
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
