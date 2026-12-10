package br.com.lumenet.device;

import java.io.IOException;
import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeviceDiscoveryServiceTest {

    @Test
    void createsServiceBeanWithSpringDespiteTestConstructors() {
        try (AnnotationConfigApplicationContext context =
                     new AnnotationConfigApplicationContext()) {
            context.registerBean(
                    AllowedTargetPolicy.class,
                    () -> new AllowedTargetPolicy()
            );
            context.register(DeviceDiscoveryService.class);
            context.refresh();

            assertFalse(context.getBean(DeviceDiscoveryService.class).status().configured());
        }
    }

    @Test
    void returnsReachableCandidatesWithoutPersistingDevices() {
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("192.0.2.0/24"), false),
                (address, timeout) -> address.getHostAddress().endsWith(".1")
        );

        DeviceDiscoveryResponse result = service.discover("192.0.2.0/30");

        assertEquals(
                List.of(new DeviceDiscoveryCandidate("192.0.2.1")),
                result.candidates()
        );
    }

    @Test
    void detectsWhenAReachableHostUsesAnUnregisteredMac() {
        AtomicReference<String> observedMacAddress =
                new AtomicReference<>("AA:BB:CC:DD:EE:99");
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("192.0.2.0/24"), false),
                (address, timeout) -> true,
                host -> observedMacAddress.get(),
                Duration.ofSeconds(1)
        );

        assertTrue(service.isHostMacMismatch(
                "192.0.2.1",
                List.of("AA:BB:CC:DD:EE:01")
        ));
        observedMacAddress.set("aa-bb-cc-dd-ee-01");
        assertFalse(service.isHostMacMismatch(
                "192.0.2.1",
                List.of("AA:BB:CC:DD:EE:01")
        ));
        observedMacAddress.set(null);
        assertFalse(service.isHostMacMismatch(
                "192.0.2.1",
                List.of("AA:BB:CC:DD:EE:01")
        ));
        assertFalse(service.isHostMacMismatch(
                "198.51.100.1",
                List.of("AA:BB:CC:DD:EE:01")
        ));
    }

    @Test
    void rejectsCidrOutsideConfiguredNetworksBeforeProbing() {
        AtomicInteger probes = new AtomicInteger();
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("192.0.2.0/24"), false),
                (address, timeout) -> {
                    probes.incrementAndGet();
                    return true;
                }
        );

        assertThrows(
                DeviceDiscoveryException.class,
                () -> service.discover("198.51.100.0/30")
        );
        assertEquals(0, probes.get());
    }

    @Test
    void rejectsInvalidAndOversizedNetworksBeforeProbing() {
        AtomicInteger probes = new AtomicInteger();
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("192.0.2.0/22"), false),
                (address, timeout) -> {
                    probes.incrementAndGet();
                    return true;
                }
        );

        assertThrows(DeviceDiscoveryException.class,
                () -> service.discover("example.com/24"));
        assertThrows(DeviceDiscoveryException.class,
                () -> service.discover("192.0.2.0/23"));
        assertEquals(0, probes.get());
    }

    @Test
    void revalidatesEveryReachableCandidateAgainstTheTargetPolicy() {
        AtomicInteger probes = new AtomicInteger();
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("169.254.0.0/24"), false),
                (address, timeout) -> {
                    probes.incrementAndGet();
                    return true;
                }
        );

        assertTrue(service.discover("169.254.0.0/30").candidates().isEmpty());
        assertEquals(0, probes.get());
    }

    @Test
    void refusesDiscoveryWhenNoAllowedNetworkIsConfigured() {
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(),
                (address, timeout) -> true
        );

        assertThrows(
                DeviceDiscoveryException.class,
                () -> service.discover("192.0.2.0/30")
        );
        assertEquals(false, service.status().configured());
    }

    @Test
    void ignoresProbeAndMacResolverFailuresWithoutFailingTheDiscovery() {
        DeviceDiscoveryService probeFailureService = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("192.0.2.0/24"), false),
                (address, timeout) -> {
                    throw new IllegalStateException("Falha simulada da sonda");
                }
        );
        assertTrue(probeFailureService.discover("192.0.2.0/30").candidates().isEmpty());

        DeviceDiscoveryService macFailureService = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("192.0.2.0/24"), false),
                (address, timeout) -> address.getHostAddress().endsWith(".1"),
                host -> {
                    throw new IllegalStateException("Falha simulada da resolução MAC");
                },
                Duration.ofSeconds(1)
        );
        assertEquals(
                List.of(new DeviceDiscoveryCandidate("192.0.2.1")),
                macFailureService.discover("192.0.2.0/30").candidates()
        );
    }

    @Test
    void rejectsDiscoveryAfterItsPersistedTargetCidrIsRemoved() {
        AllowedTargetCidrRepository repository = mock(AllowedTargetCidrRepository.class);
        AtomicReference<List<AllowedTargetCidr>> persistedCidrs = new AtomicReference<>(
                List.of(new AllowedTargetCidr("192.0.2.0/24", "ADMIN"))
        );
        when(repository.findAll()).thenAnswer(ignored -> persistedCidrs.get());
        AtomicInteger probes = new AtomicInteger();
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(repository, false),
                (address, timeout) -> {
                    probes.incrementAndGet();
                    return true;
                }
        );

        assertFalse(service.discover("192.0.2.0/30").candidates().isEmpty());
        int probesBeforeRemoval = probes.get();
        persistedCidrs.set(List.of());

        assertThrows(DeviceDiscoveryException.class, () -> service.discover("192.0.2.0/30"));
        assertEquals(probesBeforeRemoval, probes.get());
    }

    @Test
    void recoversAnAddressWhenExactlyOneAuthorizedHostMatchesAnyRegisteredMac() {
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("192.0.2.0/30"), false),
                (address, timeout) -> address.getHostAddress().endsWith(".2"),
                host -> host.endsWith(".2") ? "AA:BB:CC:DD:EE:02" : null,
                () -> List.of(CidrRange.parseLiteral("192.0.2.0/30")),
                Duration.ofSeconds(1)
        );

        DeviceMacRecoveryResult result = service.recoverHost(
                List.of("AA:BB:CC:DD:EE:01", "aa-bb-cc-dd-ee-02")
        );

        assertTrue(result.recovered());
        assertEquals("192.0.2.2", result.host());
    }

    @Test
    void refusesToChangeHostWhenMultipleAuthorizedAddressesMatch() {
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("192.0.2.0/30"), false),
                (address, timeout) -> address.getHostAddress().endsWith(".1")
                        || address.getHostAddress().endsWith(".2"),
                host -> "AA:BB:CC:DD:EE:02",
                () -> List.of(CidrRange.parseLiteral("192.0.2.0/30")),
                Duration.ofSeconds(1)
        );

        DeviceMacRecoveryResult result =
                service.recoverHost(List.of("AA:BB:CC:DD:EE:02"));

        assertFalse(result.recovered());
        assertTrue(result.message().contains("Mais de um endereço"));
    }

    @Test
    void skipsAutomaticRecoveryWhenAuthorizedScopeExceedsAddressLimit() {
        AtomicInteger probes = new AtomicInteger();
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("192.0.2.0/23"), false),
                (address, timeout) -> {
                    probes.incrementAndGet();
                    return true;
                },
                host -> "AA:BB:CC:DD:EE:02",
                () -> List.of(CidrRange.parseLiteral("192.0.2.0/23")),
                Duration.ofSeconds(1)
        );

        DeviceMacRecoveryResult result =
                service.recoverHost(List.of("AA:BB:CC:DD:EE:02"));

        assertFalse(result.recovered());
        assertTrue(result.message().contains("limite de 256"));
        assertEquals(0, probes.get());
    }

    @Test
    void doesNotSearchAuthorizedNetworksThatAreNotDirectlyConnected() {
        AtomicInteger probes = new AtomicInteger();
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(
                        List.of("192.0.2.0/24", "198.51.100.0/30"),
                        false
                ),
                (address, timeout) -> {
                    probes.incrementAndGet();
                    return true;
                },
                host -> host.startsWith("198.51.100.")
                        ? "AA:BB:CC:DD:EE:02"
                        : null,
                () -> List.of(CidrRange.parseLiteral("192.0.2.0/30")),
                Duration.ofSeconds(1)
        );

        DeviceMacRecoveryResult result =
                service.recoverHost(List.of("AA:BB:CC:DD:EE:02"));

        assertFalse(result.recovered());
        assertTrue(result.message().contains("Nenhum dispositivo"));
        assertEquals(4, probes.get());
    }

    @Test
    void limitsTheNumberAndConcurrencyOfReachabilityProbes() {
        AtomicInteger probes = new AtomicInteger();
        AtomicInteger activeProbes = new AtomicInteger();
        AtomicInteger maximumActiveProbes = new AtomicInteger();
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("192.0.2.0/24"), false),
                (address, timeout) -> {
                    assertEquals(DeviceDiscoveryService.PROBE_TIMEOUT_MILLISECONDS, timeout);
                    probes.incrementAndGet();
                    int active = activeProbes.incrementAndGet();
                    maximumActiveProbes.accumulateAndGet(active, Math::max);
                    try {
                        Thread.sleep(5);
                        return true;
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Sonda interrompida", exception);
                    } finally {
                        activeProbes.decrementAndGet();
                    }
                }
        );

        DeviceDiscoveryResponse result = service.discover("192.0.2.0/24");

        assertEquals(DeviceDiscoveryService.MAX_ADDRESSES, probes.get());
        assertTrue(maximumActiveProbes.get() <= DeviceDiscoveryService.MAX_CONCURRENT_PROBES);
        assertEquals(DeviceDiscoveryService.MAX_ADDRESSES, result.candidates().size());
    }

    @Test
    void stopsWaitingWhenTheExecutionDeadlineExpires() {
        DeviceDiscoveryService service = new DeviceDiscoveryService(
                new AllowedTargetPolicy(List.of("192.0.2.0/24"), false),
                (address, timeout) -> {
                    try {
                        Thread.sleep(5_000);
                        return true;
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Sonda interrompida", exception);
                    }
                },
                Duration.ofMillis(100)
        );
        long startedAt = System.nanoTime();

        assertTrue(service.discover("192.0.2.0/24").candidates().isEmpty());

        assertTrue(Duration.ofNanos(System.nanoTime() - startedAt)
                .compareTo(Duration.ofSeconds(1)) < 0);
    }
}
