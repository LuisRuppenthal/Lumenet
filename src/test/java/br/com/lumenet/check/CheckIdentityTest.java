package br.com.lumenet.check;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import br.com.lumenet.device.CheckType;
import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CheckIdentityTest {

    private static final UUID CHECK_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:30Z");
    private static final String IP = "192.0.2.10";
    private static final List<String> MACS = List.of("AA:BB:CC:DD:EE:01");

    @Test
    void distinguishesMissingMacMissingEvidenceAndMismatch() {
        assertEquals(CheckReason.NO_REGISTERED_MAC,
                assess(List.of(), null).reason());
        assertEquals(CheckReason.EVIDENCE_UNAVAILABLE,
                assess(MACS, null).reason());
        IdentityAssessment noRegisteredMac = assess(List.of(), evidence(
                CHECK_ID, IP, "AA:BB:CC:DD:EE:02", Duration.ofSeconds(1)
        ));
        Device withoutMac = new Device(
                "Device", IP, DeviceType.SERVER, CheckType.TCP, 443,
                null, null, 10, 1000
        );
        CheckResult noMacResult = CheckResult.fromCheck(
                withoutMac, NOW, TcpCheckOutcome.successful(12), noRegisteredMac
        );
        assertEquals(CheckOutcome.INDETERMINATE, noMacResult.getOutcome());
        assertEquals(Boolean.TRUE, noMacResult.getEvidenceValid());
        assertEquals("AA:BB:CC:DD:EE:02", noMacResult.getObservedMac());

        IdentityAssessment mismatch = assess(MACS, evidence(
                CHECK_ID, IP, "AA:BB:CC:DD:EE:02", Duration.ofSeconds(1)
        ));
        assertEquals(IdentityStatus.MISMATCH, mismatch.status());
        assertEquals(CheckReason.MAC_MISMATCH, mismatch.reason());

        CheckResult result = CheckResult.fromCheck(
                device(), NOW, TcpCheckOutcome.successful(12), mismatch
        );
        assertEquals(Connectivity.SUCCESS, result.getConnectivity());
        assertEquals(CheckOutcome.INDETERMINATE, result.getOutcome());
        assertEquals("AA:BB:CC:DD:EE:02", result.getObservedMac());
        assertEquals(1000L, result.getEvidenceAgeMs());
        assertEquals(Boolean.TRUE, result.getEvidenceValid());
        assertNull(CheckResultResponse.from(result).success());
    }

    @Test
    void rejectsExpiredOrUncorrelatedEvidence() {
        IdentityAssessment expired = assess(MACS, evidence(
                CHECK_ID, IP, MACS.getFirst(), Duration.ofSeconds(31)
        ));
        assertEquals(CheckReason.EVIDENCE_EXPIRED, expired.reason());
        CheckResult result = CheckResult.fromCheck(
                device(), NOW, TcpCheckOutcome.successful(5), expired
        );
        assertEquals(CheckOutcome.INDETERMINATE, result.getOutcome());
        assertEquals(Boolean.FALSE, result.getEvidenceValid());
        assertEquals(CheckReason.EVIDENCE_UNAVAILABLE, assess(MACS, evidence(
                UUID.randomUUID(), IP, MACS.getFirst(), Duration.ZERO
        )).reason());
        assertEquals(CheckReason.EVIDENCE_UNAVAILABLE, assess(MACS, evidence(
                CHECK_ID, "192.0.2.11", MACS.getFirst(), Duration.ZERO
        )).reason());
        assertEquals(CheckReason.EVIDENCE_UNAVAILABLE, assess(MACS, new IdentityEvidence(
                CHECK_ID, IP, MACS.getFirst(), null, "local",
                NOW, Duration.ZERO
        )).reason());
    }

    @Test
    void confirmedResultRequiresMatchingCurrentEvidenceAndProtocolAttempt() {
        IdentityAssessment matching = assess(MACS, evidence(
                CHECK_ID, IP, "aa-bb-cc-dd-ee-01", Duration.ofSeconds(30)
        ));
        assertEquals(IdentityStatus.CONFIRMED, matching.status());

        CheckResult success = CheckResult.fromCheck(
                device(), NOW, TcpCheckOutcome.successful(5), matching
        );
        CheckResult failure = CheckResult.fromCheck(
                device(), NOW, TcpCheckOutcome.failed(5, "Falha"), matching
        );
        CheckResult blocked = CheckResult.fromCheck(
                device(), NOW, TcpCheckOutcome.targetRejected("Alvo não autorizado"), matching
        );
        assertEquals(CheckOutcome.CONFIRMED_SUCCESS, success.getOutcome());
        assertEquals(CheckOutcome.CONFIRMED_FAILURE, failure.getOutcome());
        assertEquals(CheckOutcome.INDETERMINATE, blocked.getOutcome());
        assertEquals(Connectivity.NOT_CHECKED, blocked.getConnectivity());
        assertEquals(CheckReason.TARGET_REJECTED, blocked.getOutcomeReason());
        assertNull(CheckResultResponse.from(blocked).success());
    }

    @Test
    void legacyResultRemainsAvailableButNotConfirmed() {
        CheckResult result = new CheckResult(device(), NOW, true, 5, null);

        assertEquals(Connectivity.UNKNOWN, result.getConnectivity());
        assertEquals(IdentityStatus.UNKNOWN, result.getIdentityStatus());
        assertEquals(CheckOutcome.INDETERMINATE, result.getOutcome());
        assertNull(CheckResultResponse.from(result).success());
        assertEquals(Boolean.TRUE, CheckResultV2Response.from(result).legacySuccess());
    }

    private IdentityAssessment assess(List<String> aliases, IdentityEvidence evidence) {
        return IdentityAssessment.assess(aliases, CHECK_ID, IP, NOW, evidence);
    }

    private IdentityEvidence evidence(
            UUID checkId, String address, String mac, Duration age
    ) {
        return new IdentityEvidence(
                checkId, address, mac, "ethernet", "local",
                NOW.minus(age), age
        );
    }

    private Device device() {
        return Device.withMacAddresses(
                "Device", IP, MACS, DeviceType.SERVER, CheckType.TCP, 443,
                null, null, 10, 1000
        );
    }
}
