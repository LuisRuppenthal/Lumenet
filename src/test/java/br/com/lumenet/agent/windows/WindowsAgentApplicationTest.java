package br.com.lumenet.agent.windows;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class WindowsAgentApplicationTest {
    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final ByteArrayOutputStream error = new ByteArrayOutputStream();
    private final PrintStream out = new PrintStream(output, true, StandardCharsets.UTF_8);
    private final PrintStream err = new PrintStream(error, true, StandardCharsets.UTF_8);
    private final WindowsAgentStatus.Report report = new WindowsAgentStatus.Report(
            Instant.parse("2026-01-01T00:00:00Z"),
            WindowsAgentStatus.NetworkState.IPV4_CANDIDATE_PRESENT, List.of());

    @Test
    void startsAndRefreshesLocalInventoryUntilShutdown() {
        AtomicInteger calls = new AtomicInteger();
        int result = WindowsAgentApplication.run(new String[0], "Windows 11", () -> {
            calls.incrementAndGet();
            return report;
        }, () -> calls.get() == 2, out, err);

        assertEquals(0, result);
        assertEquals(2, calls.get());
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("identidade não verificadas"));
        assertEquals("", error.toString(StandardCharsets.UTF_8));
    }

    @Test
    void failsOnInventoryErrorInsteadOfReportingAnEmptyInventory() {
        int result = WindowsAgentApplication.run(new String[0], "Windows 11", () -> {
            throw new SocketException("interface indisponível");
        }, () -> true, out, err);

        assertEquals(1, result);
        assertTrue(error.toString(StandardCharsets.UTF_8).contains("interface indisponível"));
    }

    @Test
    void failsIfInventoryBecomesUnavailableAfterStartup() {
        AtomicInteger calls = new AtomicInteger();
        int result = WindowsAgentApplication.run(new String[0], "Windows 11", () -> {
            if (calls.incrementAndGet() == 2) {
                throw new SocketException("interface removida");
            }
            return report;
        }, () -> false, out, err);

        assertEquals(1, result);
        assertEquals(2, calls.get());
        assertTrue(error.toString(StandardCharsets.UTF_8).contains("interface removida"));
    }

    @Test
    void rejectsArgumentsAndOtherOperatingSystemsBeforeInventory() {
        AtomicInteger calls = new AtomicInteger();
        WindowsAgentApplication.Inventory inventory = () -> {
            calls.incrementAndGet();
            return report;
        };

        assertEquals(1, WindowsAgentApplication.run(new String[] { "--collect" }, "Windows 11",
                inventory, () -> true, out, err));
        assertEquals(1, WindowsAgentApplication.run(new String[0], "Linux",
                inventory, () -> true, out, err));
        assertEquals(0, calls.get());
    }

    @Test
    void retriesCommunicationWithoutLoggingSecretsOrPretendingConnectivity() throws Exception {
        AgentChannelClient client = mock(AgentChannelClient.class);
        when(client.report(org.mockito.ArgumentMatchers.any()))
                .thenThrow(new java.io.IOException("segredo sintético"))
                .thenReturn(true);
        AtomicInteger waits = new AtomicInteger();
        int result = WindowsAgentApplication.run(new String[0], "Windows 11", () -> report,
                () -> waits.incrementAndGet() == 2,
                new WindowsAgentApplication.Communication(client, false), out, err);
        assertEquals(0, result);
        assertTrue(error.toString(StandardCharsets.UTF_8).contains("nova tentativa"));
        assertTrue(!error.toString(StandardCharsets.UTF_8).contains("segredo sintético"));
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("identidade não verificadas"));
    }

    @Test
    void pollsForScansOnlyWhenExplicitlyEnabled() throws Exception {
        AgentChannelClient client = mock(AgentChannelClient.class);
        when(client.report(org.mockito.ArgumentMatchers.any())).thenReturn(true);
        when(client.claimNextScan()).thenReturn(Optional.empty());

        assertEquals(0, WindowsAgentApplication.run(new String[0], "Windows 11", () -> report,
                () -> true, new WindowsAgentApplication.Communication(client, false), out, err));
        verify(client, never()).claimNextScan();
        assertEquals(0, WindowsAgentApplication.run(new String[0], "Windows 11", () -> report,
                () -> true, new WindowsAgentApplication.Communication(client, false, true), out, err));
        verify(client).claimNextScan();
    }

    @Test
    void pollsEnabledCommandsBeforeTheirThirtySecondExpiration() {
        AgentChannelClient client = mock(AgentChannelClient.class);
        assertTrue(WindowsAgentApplication.pollIntervalSeconds(
                new WindowsAgentApplication.Communication(client, true, false)) < 30);
        assertEquals(60, WindowsAgentApplication.pollIntervalSeconds(
                new WindowsAgentApplication.Communication(client, false, false)));
    }
}
