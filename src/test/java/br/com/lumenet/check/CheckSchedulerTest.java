package br.com.lumenet.check;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import br.com.lumenet.device.CheckType;
import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceDiscoveryService;
import br.com.lumenet.device.DeviceMacRecoveryResult;
import br.com.lumenet.device.DeviceRepository;
import br.com.lumenet.device.DeviceType;
import br.com.lumenet.incident.IncidentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CheckSchedulerTest {

    private final ExecutorService executor =
            Executors.newVirtualThreadPerTaskExecutor();
    private final DeviceRepository repository = mock(DeviceRepository.class);
    private final TcpChecker tcpChecker = mock(TcpChecker.class);
    private final HttpChecker httpChecker = mock(HttpChecker.class);
    private final IcmpChecker icmpChecker = mock(IcmpChecker.class);
    private final CheckResultRepository checkResultRepository =
            mock(CheckResultRepository.class);
    private final IncidentService incidentService = mock(IncidentService.class);
    private final DeviceDiscoveryService deviceDiscoveryService =
            mock(DeviceDiscoveryService.class);
    private final List<CheckScheduler> schedulers = new java.util.ArrayList<>();

    @AfterEach
    void tearDown() {
        schedulers.forEach(scheduler -> scheduler.shutdown());
        executor.shutdownNow();
    }

    @Test
    void slowDeviceDoesNotDelayOtherDevices() throws Exception {
        Device slow = device("slow", 10);
        Device fast = device("fast", 10);
        when(repository.findAll()).thenReturn(List.of(slow, fast));
        when(repository.findById(Objects.requireNonNull(slow.getId())))
                .thenReturn(Optional.of(slow));
        when(repository.findById(Objects.requireNonNull(fast.getId())))
                .thenReturn(Optional.of(fast));

        CountDownLatch slowStarted = new CountDownLatch(1);
        CountDownLatch releaseSlow = new CountDownLatch(1);
        CountDownLatch fastChecked = new CountDownLatch(1);
        when(tcpChecker.check(slow)).thenAnswer(invocation -> {
            slowStarted.countDown();
            releaseSlow.await(5, TimeUnit.SECONDS);
            return TcpCheckOutcome.successful(100);
        });
        when(tcpChecker.check(fast)).thenAnswer(invocation -> {
            fastChecked.countDown();
            return TcpCheckOutcome.successful(1);
        });

        CheckScheduler scheduler = schedulerAt(Instant.parse("2026-01-01T00:00:00Z"));
        scheduler.runScheduledChecks();

        assertTrue(slowStarted.await(1, TimeUnit.SECONDS));
        assertTrue(fastChecked.await(1, TimeUnit.SECONDS));
        releaseSlow.countDown();
    }

    @Test
    void disabledDeviceIsNotChecked() {
        Device disabled = device("disabled", 10);
        disabled.deactivate();
        when(repository.findAll()).thenReturn(List.of(disabled));

        schedulerAt(Instant.parse("2026-01-01T00:00:00Z")).runScheduledChecks();

        org.mockito.Mockito.verify(tcpChecker, org.mockito.Mockito.never()).check(disabled);
        org.mockito.Mockito.verify(httpChecker, org.mockito.Mockito.never()).check(disabled);
    }

    @Test
    void minimumIntervalIsMeasuredBetweenStarts() throws Exception {
        Device device = device("device", 10);
        when(repository.findAll()).thenReturn(List.of(device));
        when(repository.findById(Objects.requireNonNull(device.getId())))
                .thenReturn(Optional.of(device));
        CountDownLatch firstChecked = new CountDownLatch(1);
        CountDownLatch secondChecked = new CountDownLatch(1);
        AtomicInteger checks = new AtomicInteger();
        when(tcpChecker.check(device)).thenAnswer(invocation -> {
            if (checks.incrementAndGet() == 1) {
                firstChecked.countDown();
            } else {
                secondChecked.countDown();
            }
            return TcpCheckOutcome.successful(1);
        });

        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        ExecutorService schedulerExecutor = Executors.newSingleThreadExecutor();
        CheckScheduler scheduler = new CheckScheduler(
                repository,
                tcpChecker,
                httpChecker,
                icmpChecker,
                checkResultRepository,
                incidentService,
                clock,
                schedulerExecutor
        );
        schedulers.add(scheduler);

        scheduler.runScheduledChecks();
        assertTrue(firstChecked.await(1, TimeUnit.SECONDS));
        schedulerExecutor.submit(() -> { }).get(1, TimeUnit.SECONDS);
        clock.advance(Duration.ofSeconds(9));
        scheduler.runScheduledChecks();
        clock.advance(Duration.ofSeconds(1));
        scheduler.runScheduledChecks();

        assertTrue(secondChecked.await(1, TimeUnit.SECONDS));
        org.mockito.Mockito.verify(tcpChecker,
                org.mockito.Mockito.times(2)).check(device);
    }

    @Test
    void sameDeviceIsNotStartedSimultaneously() throws Exception {
        Device device = device("device", 10);
        when(repository.findAll()).thenReturn(List.of(device));
        when(repository.findById(Objects.requireNonNull(device.getId())))
                .thenReturn(Optional.of(device));

        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(tcpChecker.check(device)).thenAnswer(invocation -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return TcpCheckOutcome.successful(1);
        });

        CheckScheduler scheduler = schedulerAt(Instant.parse("2026-01-01T00:00:00Z"));
        scheduler.runScheduledChecks();
        assertTrue(started.await(1, TimeUnit.SECONDS));

        scheduler.runScheduledChecks();
        release.countDown();
        Thread.sleep(100);
        org.mockito.Mockito.verify(tcpChecker,
                org.mockito.Mockito.times(1)).check(device);
    }

    @SuppressWarnings("null")
    @Test
    void successfulCheckIsPersistedWithLatencyAndNoError() throws Exception {
        Device device = device("successful", 10);
        when(repository.findAll()).thenReturn(List.of(device));
        when(repository.findById(Objects.requireNonNull(device.getId())))
                .thenReturn(Optional.of(device));
        CountDownLatch saved = new CountDownLatch(1);
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        when(tcpChecker.check(device)).thenAnswer(invocation -> {
            clock.advance(Duration.ofSeconds(30));
            return TcpCheckOutcome.successful(37);
        });
        org.mockito.Mockito.doAnswer(invocation -> {
            saved.countDown();
            return invocation.getArgument(0);
        }).when(checkResultRepository).save(org.mockito.Mockito.any(CheckResult.class));

        CheckScheduler scheduler = new CheckScheduler(
                repository,
                tcpChecker,
                httpChecker,
                icmpChecker,
                checkResultRepository,
                incidentService,
                clock,
                executor
        );
        schedulers.add(scheduler);

        scheduler.runScheduledChecks();

        assertTrue(saved.await(1, TimeUnit.SECONDS));
        org.mockito.ArgumentCaptor<CheckResult> captor =
                org.mockito.ArgumentCaptor.forClass(CheckResult.class);
        org.mockito.Mockito.verify(checkResultRepository).save(captor.capture());
        CheckResult result = captor.getValue();
        assertEquals(device.getId(), result.getDeviceId());
        assertEquals(Instant.parse("2026-01-01T00:00:00Z"), result.getCheckedAtUtc());
        assertTrue(result.isSuccess());
        assertEquals(37, result.getLatencyMs());
        assertNull(result.getErrorMessage());
        org.mockito.Mockito.verify(incidentService)
                .processCheckOutcome(Objects.requireNonNull(device.getId()), true);
    }

    @SuppressWarnings("null")
    @Test
    void failedCheckIsPersistedWithLatencyAndErrorReason() throws Exception {
        Device device = device("failed", 10);
        when(repository.findAll()).thenReturn(List.of(device));
        when(repository.findById(Objects.requireNonNull(device.getId())))
                .thenReturn(Optional.of(device));
        CountDownLatch saved = new CountDownLatch(1);
        when(tcpChecker.check(device))
                .thenReturn(TcpCheckOutcome.failed(125, "Tempo limite excedido"));
        org.mockito.Mockito.doAnswer(invocation -> {
            saved.countDown();
            return invocation.getArgument(0);
        }).when(checkResultRepository).save(org.mockito.Mockito.any(CheckResult.class));

        CheckScheduler scheduler = new CheckScheduler(
                repository,
                tcpChecker,
                httpChecker,
                icmpChecker,
                checkResultRepository,
                incidentService,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
                executor
        );
        schedulers.add(scheduler);

        scheduler.runScheduledChecks();

        assertTrue(saved.await(1, TimeUnit.SECONDS));
        org.mockito.ArgumentCaptor<CheckResult> captor =
                org.mockito.ArgumentCaptor.forClass(CheckResult.class);
        org.mockito.Mockito.verify(checkResultRepository).save(captor.capture());
        CheckResult result = captor.getValue();
        assertFalse(result.isSuccess());
        assertEquals(125, result.getLatencyMs());
        assertEquals("Tempo limite excedido", result.getErrorMessage());
        org.mockito.Mockito.verify(incidentService)
                .processCheckOutcome(Objects.requireNonNull(device.getId()), false);
    }

    @SuppressWarnings("null")
    @Test
    void updatesHostAndRetriesAfterFindingOneRegisteredMac() throws Exception {
        Device device = Device.withMacAddresses(
                "wireless device",
                "192.0.2.1",
                List.of("AA:BB:CC:DD:EE:01", "AA:BB:CC:DD:EE:02"),
                DeviceType.COMPUTER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );
        setId(device);
        when(repository.findAll()).thenReturn(List.of(device));
        when(repository.findById(Objects.requireNonNull(device.getId())))
                .thenReturn(Optional.of(device));
        when(tcpChecker.check(device)).thenAnswer(invocation ->
                device.getHost().equals("192.0.2.1")
                        ? TcpCheckOutcome.failed(125, "Tempo limite excedido")
                        : TcpCheckOutcome.successful(18)
        );
        when(deviceDiscoveryService.recoverHost(device.getMacAddresses()))
                .thenReturn(new DeviceMacRecoveryResult("192.0.2.2", null));
        CountDownLatch saved = new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            saved.countDown();
            return invocation.getArgument(0);
        }).when(checkResultRepository).save(org.mockito.Mockito.any(CheckResult.class));

        CheckScheduler scheduler = new CheckScheduler(
                repository,
                tcpChecker,
                httpChecker,
                icmpChecker,
                checkResultRepository,
                incidentService,
                deviceDiscoveryService,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
                executor
        );
        schedulers.add(scheduler);

        scheduler.runScheduledChecks();

        assertTrue(saved.await(1, TimeUnit.SECONDS));
        assertEquals("192.0.2.2", device.getHost());
        org.mockito.Mockito.verify(repository).saveAndFlush(device);
        org.mockito.Mockito.verify(tcpChecker, org.mockito.Mockito.times(2)).check(device);
        org.mockito.Mockito.verify(incidentService)
                .processCheckOutcome(Objects.requireNonNull(device.getId()), true);
    }

    @SuppressWarnings("null")
    @Test
    void updatesHostWhenSuccessfulIpRespondsWithAnUnregisteredMac() throws Exception {
        Device device = Device.withMacAddresses(
                "wireless device",
                "192.0.2.1",
                List.of("AA:BB:CC:DD:EE:01"),
                DeviceType.COMPUTER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );
        setId(device);
        when(repository.findAll()).thenReturn(List.of(device));
        when(repository.findById(Objects.requireNonNull(device.getId())))
                .thenReturn(Optional.of(device));
        when(tcpChecker.check(device)).thenAnswer(invocation ->
                device.getHost().equals("192.0.2.1")
                        ? TcpCheckOutcome.successful(98)
                        : TcpCheckOutcome.successful(20)
        );
        when(deviceDiscoveryService.isHostMacMismatch(
                device.getHost(),
                device.getMacAddresses()
        )).thenReturn(true);
        when(deviceDiscoveryService.recoverHost(device.getMacAddresses()))
                .thenReturn(new DeviceMacRecoveryResult("192.0.2.2", null));
        CountDownLatch saved = new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            saved.countDown();
            return invocation.getArgument(0);
        }).when(checkResultRepository).save(org.mockito.Mockito.any(CheckResult.class));

        CheckScheduler scheduler = new CheckScheduler(
                repository,
                tcpChecker,
                httpChecker,
                icmpChecker,
                checkResultRepository,
                incidentService,
                deviceDiscoveryService,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
                executor
        );
        schedulers.add(scheduler);

        scheduler.runScheduledChecks();

        assertTrue(saved.await(1, TimeUnit.SECONDS));
        assertEquals("192.0.2.2", device.getHost());
        org.mockito.Mockito.verify(repository).saveAndFlush(device);
        org.mockito.Mockito.verify(tcpChecker, org.mockito.Mockito.times(2)).check(device);
        org.mockito.Mockito.verify(incidentService)
                .processCheckOutcome(Objects.requireNonNull(device.getId()), true);
    }

    @SuppressWarnings("null")
    @Test
    void recordsFailureWhenSuccessfulIpHasDifferentMacAndCannotBeRecovered() throws Exception {
        Device device = Device.withMacAddresses(
                "wireless device",
                "192.0.2.1",
                List.of("AA:BB:CC:DD:EE:01"),
                DeviceType.COMPUTER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );
        setId(device);
        when(repository.findAll()).thenReturn(List.of(device));
        when(repository.findById(Objects.requireNonNull(device.getId())))
                .thenReturn(Optional.of(device));
        when(tcpChecker.check(device)).thenReturn(TcpCheckOutcome.successful(98));
        when(deviceDiscoveryService.isHostMacMismatch(
                device.getHost(),
                device.getMacAddresses()
        )).thenReturn(true);
        when(deviceDiscoveryService.recoverHost(device.getMacAddresses()))
                .thenReturn(new DeviceMacRecoveryResult(
                        null,
                        "Nenhum dispositivo com os MACs cadastrados foi encontrado"
                ));
        CountDownLatch saved = new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            saved.countDown();
            return invocation.getArgument(0);
        }).when(checkResultRepository).save(org.mockito.Mockito.any(CheckResult.class));

        CheckScheduler scheduler = new CheckScheduler(
                repository,
                tcpChecker,
                httpChecker,
                icmpChecker,
                checkResultRepository,
                incidentService,
                deviceDiscoveryService,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
                executor
        );
        schedulers.add(scheduler);

        scheduler.runScheduledChecks();

        assertTrue(saved.await(1, TimeUnit.SECONDS));
        org.mockito.ArgumentCaptor<CheckResult> captor =
                org.mockito.ArgumentCaptor.forClass(CheckResult.class);
        org.mockito.Mockito.verify(checkResultRepository).save(captor.capture());
        assertFalse(captor.getValue().isSuccess());
        assertTrue(captor.getValue().getErrorMessage().contains(
                "O IP atual responde com um MAC diferente"
        ));
        assertEquals("192.0.2.1", device.getHost());
        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never())
                .saveAndFlush(device);
        org.mockito.Mockito.verify(incidentService)
                .processCheckOutcome(Objects.requireNonNull(device.getId()), false);
    }

    private CheckScheduler schedulerAt(Instant instant) {
        CheckScheduler scheduler = new CheckScheduler(
                repository,
                tcpChecker,
                httpChecker,
                icmpChecker,
                checkResultRepository,
                incidentService,
                Clock.fixed(instant, ZoneOffset.UTC),
                executor
        );
        schedulers.add(scheduler);
        return scheduler;
    }

    private Device device(String name, int intervalSeconds) {
        return device(name, intervalSeconds, CheckType.TCP, 443);
    }

    private Device device(
            String name,
            int intervalSeconds,
            CheckType checkType,
            Integer port
    ) {
        Device device = new Device(
                name,
                "127.0.0.1",
                DeviceType.SERVER,
                checkType,
                port,
                null,
                null,
                intervalSeconds,
                1000
        );
        setId(device);
        return device;
    }

    private void setId(Device device) {
        try {
            Field id = Device.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(device, UUID.randomUUID());
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @Test
    void schedulesIcmpCheckWithoutUsingTcpOrHttpChecker() throws Exception {
        Device device = device("icmp-device", 10, CheckType.ICMP, null);
        when(repository.findAll()).thenReturn(List.of(device));
        when(repository.findById(Objects.requireNonNull(device.getId())))
                .thenReturn(Optional.of(device));

        CountDownLatch checked = new CountDownLatch(1);
        when(icmpChecker.check(device)).thenAnswer(invocation -> {
            checked.countDown();
            return TcpCheckOutcome.successful(2);
        });

        schedulerAt(Instant.parse("2026-01-01T00:00:00Z")).runScheduledChecks();

        assertTrue(checked.await(1, TimeUnit.SECONDS));
        org.mockito.Mockito.verify(tcpChecker, org.mockito.Mockito.never()).check(device);
        org.mockito.Mockito.verify(httpChecker, org.mockito.Mockito.never()).check(device);
    }

    private static class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
