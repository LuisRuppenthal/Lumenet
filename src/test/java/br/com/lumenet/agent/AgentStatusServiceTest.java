package br.com.lumenet.agent;

import java.time.Instant;
import java.util.List;

import br.com.lumenet.agent.windows.WindowsAgentStatus;
import br.com.lumenet.agent.windows.WindowsNetworkInterfaces;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentStatusServiceTest {
    private static final Instant ISSUED = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant RECEIVED = ISSUED.plusSeconds(5);

    @Test
    void acceptsConsistentInventoryAndRejectsOldOrFutureCapture() {
        assertDoesNotThrow(() -> AgentStatusService.validateReport(report(ISSUED, "192.0.2.1"),
                ISSUED, RECEIVED));
        assertThrows(AgentSecurityException.class, () -> AgentStatusService.validateReport(
                report(ISSUED.minusSeconds(31), "192.0.2.1"), ISSUED, RECEIVED));
        assertThrows(AgentSecurityException.class, () -> AgentStatusService.validateReport(
                report(RECEIVED.plusSeconds(31), "192.0.2.1"), ISSUED, RECEIVED));
    }

    @Test
    void rejectsInvalidAddressesAndInconsistentState() {
        assertThrows(AgentSecurityException.class, () -> AgentStatusService.validateReport(
                report(ISSUED, "999.0.2.1"), ISSUED, RECEIVED));
        assertThrows(AgentSecurityException.class, () -> AgentStatusService.validateReport(
                report(ISSUED, "192.00.2.1"), ISSUED, RECEIVED));
        var inconsistent = new WindowsAgentStatus.Report(ISSUED,
                WindowsAgentStatus.NetworkState.NO_IPV4_CANDIDATE, report(ISSUED, "192.0.2.1").interfaces());
        assertThrows(AgentSecurityException.class,
                () -> AgentStatusService.validateReport(inconsistent, ISSUED, RECEIVED));
    }

    private static WindowsAgentStatus.Report report(Instant captured, String address) {
        var network = new WindowsNetworkInterfaces.LocalInterface("ethernet", "Ethernet", 1, true, false,
                List.of(new WindowsNetworkInterfaces.Ipv4Address(address, 24)));
        return new WindowsAgentStatus.Report(captured,
                WindowsAgentStatus.NetworkState.IPV4_CANDIDATE_PRESENT, List.of(network));
    }
}
