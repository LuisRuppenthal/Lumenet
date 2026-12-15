package br.com.lumenet.agent.windows.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WindowsScanTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final WindowsScan.LocalNetwork LOCAL =
            new WindowsScan.LocalNetwork(7, true, "192.168.10.1", 24);

    private WindowsScan.Command command(String cidr) {
        return new WindowsScan.Command(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                cidr, NOW.minusSeconds(1), NOW.plusSeconds(29));
    }

    @Test
    void restrictsScopeToCommandPolicyAndConnectedInterface() {
        var command = command("192.168.10.0/24");
        var plan = WindowsScan.plan(command, List.of("192.168.10.4/30"),
                List.of(LOCAL, new WindowsScan.LocalNetwork(8, false, "192.168.10.2", 24)), NOW);

        assertEquals(command, plan.command());
        assertEquals(List.of(
                new WindowsScan.Target(7, "192.168.10.1", "192.168.10.4"),
                new WindowsScan.Target(7, "192.168.10.1", "192.168.10.5"),
                new WindowsScan.Target(7, "192.168.10.1", "192.168.10.6"),
                new WindowsScan.Target(7, "192.168.10.1", "192.168.10.7")), plan.targets());
        var result = WindowsScan.collect(plan);
        assertEquals(command, result.command());
        assertFalse(result.complete());
        assertTrue(result.reason().contains("desabilitada"));
    }

    @Test
    void deniesEmptyPolicyInvalidInputsExpiredCommandsAndRoutedNetworks() {
        var command = command("192.168.10.0/24");
        assertTrue(WindowsScan.plan(command, List.of(), List.of(LOCAL), NOW).targets().isEmpty());
        assertTrue(WindowsScan.plan(command, List.of("192.168.010.0/24"), List.of(LOCAL), NOW)
                .targets().isEmpty());
        assertTrue(WindowsScan.plan(command, List.of("192.168.20.0/24"), List.of(LOCAL), NOW)
                .targets().isEmpty());
        assertTrue(WindowsScan.plan(command, List.of("192.168.10.0/24"), List.of(LOCAL),
                command.expiresAt()).targets().isEmpty());
        assertTrue(WindowsScan.plan(command("example.com/24"), List.of("0.0.0.0/0"),
                List.of(LOCAL), NOW).targets().isEmpty());
    }

    @Test
    void enforcesBoundAcrossInterfacesAndDeduplicatesOverlappingPolicies() {
        var cmd = command("10.0.0.0/23");
        var local = new WindowsScan.LocalNetwork(1, true, "10.0.0.1", 23);
        var denied = WindowsScan.plan(cmd, List.of("10.0.0.0/23"), List.of(local), NOW);
        assertTrue(denied.targets().isEmpty());
        assertTrue(denied.reason().contains("256"));

        var allowed = WindowsScan.plan(cmd, List.of("10.0.0.0/24", "10.0.0.0/24"),
                List.of(local), NOW);
        assertEquals(254, allowed.targets().size());

        var another = new WindowsScan.LocalNetwork(2, true, "10.0.0.2", 23);
        var multiple = WindowsScan.plan(cmd, List.of("10.0.0.0/24"),
                List.of(local, another), NOW);
        assertTrue(multiple.targets().isEmpty());
        assertTrue(multiple.reason().contains("256"));
    }

    @Test
    void excludesBlockedDestinationsAndNeverConfirmsAPlan() {
        var network = new WindowsScan.LocalNetwork(1, true, "100.100.100.201", 24);
        var plan = WindowsScan.plan(command("100.100.100.200/31"),
                List.of("100.100.100.200/31"), List.of(network), NOW);
        assertTrue(plan.targets().isEmpty());
        assertFalse(WindowsScan.collect(plan).complete());
        var link = new WindowsScan.LocalNetwork(1, true, "169.254.1.1", 24);
        assertTrue(WindowsScan.plan(command("169.254.1.0/24"),
                List.of("169.254.1.0/24"), List.of(link), NOW).targets().isEmpty());
    }
}
