package br.com.lumenet.check;

import java.time.Duration;
import java.time.Instant;

import br.com.lumenet.device.CheckType;
import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceType;
import br.com.lumenet.device.LatencyThresholds;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LatencyStatusTest {
    private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");
    private final Device device = new Device(
            "Teste", "192.0.2.1", DeviceType.SERVER, CheckType.TCP, 443,
            null, null, 10, 1000
    );
    private final IdentityAssessment confirmed = new IdentityAssessment(
            IdentityStatus.CONFIRMED, CheckReason.IDENTITY_CONFIRMED, null, true);
    private final IdentityAssessment unknown = new IdentityAssessment(
            IdentityStatus.UNKNOWN, CheckReason.EVIDENCE_UNAVAILABLE, null, null);

    @Test
    void classifiesAllRequiredBoundariesAndCustomThresholds() {
        long[] latencies = {19, 20, 49, 50, 99, 100, 199, 200};
        LatencyStatus[] expected = {
                LatencyStatus.DARK_GREEN, LatencyStatus.GREEN, LatencyStatus.GREEN,
                LatencyStatus.YELLOW, LatencyStatus.YELLOW, LatencyStatus.ORANGE,
                LatencyStatus.ORANGE, LatencyStatus.RED
        };
        for (int i = 0; i < latencies.length; i++) {
            assertEquals(expected[i], status(NOW, TcpCheckOutcome.successful(latencies[i]), confirmed));
        }
        device.setLatencyThresholds(new LatencyThresholds(5, 10, 15, 20));
        assertEquals(LatencyStatus.YELLOW, status(NOW, TcpCheckOutcome.successful(10), confirmed));
    }

    @Test
    void handlesFailureUnknownIdentityLegacyAndAge() {
        assertEquals(LatencyStatus.RED, status(NOW, TcpCheckOutcome.failed(1, "Falha"), confirmed));
        assertEquals(LatencyStatus.GRAY, status(NOW, TcpCheckOutcome.successful(1), unknown));
        assertEquals(LatencyStatus.GRAY, status(NOW, TcpCheckOutcome.targetRejected("Bloqueado"), confirmed));
        assertEquals(LatencyStatus.GRAY, LatencyStatus.forResult(
                new CheckResult(device, NOW, true, 1, null), NOW));
        assertEquals(LatencyStatus.DARK_GREEN, status(
                NOW.minus(Duration.ofHours(24)), TcpCheckOutcome.successful(1), confirmed));
        assertEquals(LatencyStatus.GRAY, status(
                NOW.minus(Duration.ofHours(24)).minusMillis(1), TcpCheckOutcome.successful(1), confirmed));
        assertEquals(LatencyStatus.GRAY, status(
                NOW.plusMillis(1), TcpCheckOutcome.successful(1), confirmed));
        assertEquals(LatencyStatus.GRAY, status(NOW, TcpCheckOutcome.successful(-1), confirmed));
    }

    private LatencyStatus status(Instant checkedAt, TcpCheckOutcome outcome, IdentityAssessment identity) {
        return LatencyStatus.forResult(CheckResult.fromCheck(device, checkedAt, outcome, identity), NOW);
    }
}
