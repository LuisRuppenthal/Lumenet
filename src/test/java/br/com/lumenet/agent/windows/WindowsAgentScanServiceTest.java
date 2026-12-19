package br.com.lumenet.agent.windows;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import br.com.lumenet.agent.windows.scan.WindowsScanRunner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WindowsAgentScanServiceTest {
    private final AgentChannelClient client = mock(AgentChannelClient.class);
    private final AgentChannelClient.ScanCommand command = new AgentChannelClient.ScanCommand(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "192.0.2.0/24",
            Instant.parse("2030-01-01T00:00:00Z"), Instant.parse("2030-01-01T00:00:30Z"));
    private final AgentChannelClient.Inventory inventory = () -> new WindowsAgentStatus.Report(
            Instant.parse("2030-01-01T00:00:00Z"), WindowsAgentStatus.NetworkState.NO_IPV4_CANDIDATE, List.of());

    @Test
    void retriesAnUncertainResultBeforeReleasingTheReservation() throws Exception {
        when(client.claimNextScan()).thenReturn(Optional.of(command), Optional.empty());
        doThrow(new IOException("Resposta perdida")).doNothing()
                .when(client).reportScan(command, false, "Busca incompleta", 0);
        var service = new WindowsAgentScanService(client, inventory, (scan, policies, interfaces, reservation) -> {
            reservation.reserve(scan.siteId(), scan.commandId());
            reservation.finish(scan.siteId(), scan.commandId());
            return new WindowsScanRunner.Result<>(false, "Busca incompleta", List.of());
        });

        assertThrows(IOException.class, service::pollAndExecute);
        assertFalse(service.pollAndExecute());
        verify(client, times(2)).reportScan(command, false, "Busca incompleta", 0);
        verify(client).finishScan(command);
    }

    @Test
    void doesNotFinishOrClaimAnotherSearchUntilNativeWorkActuallyStops() throws Exception {
        when(client.claimNextScan()).thenReturn(Optional.of(command), Optional.empty());
        var reservation = new AtomicReference<WindowsScanRunner.SiteReservation>();
        var service = new WindowsAgentScanService(client, inventory, (scan, policies, interfaces, current) -> {
            current.reserve(scan.siteId(), scan.commandId());
            reservation.set(current);
            return new WindowsScanRunner.Result<>(false, "Tempo esgotado", List.of());
        });

        assertTrue(service.pollAndExecute());
        assertFalse(service.pollAndExecute());
        verify(client, times(1)).claimNextScan();
        verify(client, times(0)).finishScan(command);
        reservation.get().finish(command.siteId(), command.commandId());
        assertFalse(service.pollAndExecute());
        verify(client).finishScan(command);
        verify(client, times(2)).claimNextScan();
    }
}
