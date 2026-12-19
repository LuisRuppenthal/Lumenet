package br.com.lumenet.agent;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import br.com.lumenet.device.AllowedTargetPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentEvidenceEnvelopeTest {

    private static final Instant ISSUED_AT = Instant.parse("2026-01-01T00:00:00Z");
    private static final UUID COMMAND = UUID.randomUUID();
    private static final UUID CHECK = UUID.randomUUID();
    private static final UUID AGENT = UUID.randomUUID();
    private static final UUID SITE = AgentBindingService.DEFAULT_SITE;
    private static final AllowedTargetPolicy POLICY =
            new AllowedTargetPolicy(List.of("192.0.2.0/24"), false);
    private static final AgentEvidenceEnvelope.Issued ISSUED =
            new AgentEvidenceEnvelope.Issued(COMMAND, CHECK, AGENT, SITE,
                    "192.0.2.0/24", "192.0.2.10", ISSUED_AT, ISSUED_AT.plusSeconds(30));

    @Test
    void boundsEvidenceAgeUsingOnlyServerInstants() {
        var accepted = AgentEvidenceEnvelope.validate(ISSUED, received("192.0.2.10"),
                ISSUED_AT.plusSeconds(29), POLICY);
        assertEquals(ISSUED_AT.plusSeconds(29), accepted.receivedAt());
        assertEquals(Duration.ofSeconds(29), accepted.maximumAge());
        reject(ISSUED, received("192.0.2.10"), ISSUED_AT.plusSeconds(30), POLICY);
        reject(ISSUED, received("192.0.2.10"), ISSUED_AT.minusNanos(1), POLICY);
        var tooLong = new AgentEvidenceEnvelope.Issued(COMMAND, CHECK, AGENT, SITE,
                "192.0.2.0/24", "192.0.2.10", ISSUED_AT, ISSUED_AT.plusSeconds(31));
        reject(tooLong, new AgentEvidenceEnvelope.Received(COMMAND, CHECK, AGENT, SITE,
                "192.0.2.10", "AA:BB:CC:DD:EE:01", 1, "192.0.2.2",
                "Ethernet", tooLong.expiresAt()), ISSUED_AT, POLICY);
    }

    @Test
    void rejectsUncorrelatedOrUnauthorizedEvidence() {
        reject(ISSUED, received("192.0.2.11"), ISSUED_AT, POLICY);
        reject(ISSUED, received("192.0.2.010"), ISSUED_AT, POLICY);
        reject(ISSUED, new AgentEvidenceEnvelope.Received(COMMAND, UUID.randomUUID(), AGENT, SITE,
                "192.0.2.10", "AA:BB:CC:DD:EE:01", 1, "192.0.2.2",
                "Ethernet", ISSUED.expiresAt()), ISSUED_AT, POLICY);
        reject(ISSUED, new AgentEvidenceEnvelope.Received(COMMAND, CHECK, AGENT, UUID.randomUUID(),
                "192.0.2.10", "AA:BB:CC:DD:EE:01", 1, "192.0.2.2",
                "Ethernet", ISSUED.expiresAt()), ISSUED_AT, POLICY);
        reject(ISSUED, new AgentEvidenceEnvelope.Received(COMMAND, CHECK, AGENT, SITE,
                "192.0.2.10", "AA:BB:CC:DD:EE:01", 1, "192.0.2.2",
                " ", ISSUED.expiresAt()), ISSUED_AT, POLICY);
        reject(ISSUED, new AgentEvidenceEnvelope.Received(COMMAND, CHECK, AGENT, SITE,
                "192.0.2.10", "AA:BB:CC:DD:EE:01", 1, "192.0.2.2",
                "Ethernet", ISSUED.expiresAt().plusSeconds(1)), ISSUED_AT, POLICY);
        reject(ISSUED, received("192.0.2.10"), ISSUED_AT, new AllowedTargetPolicy());
        var outside = new AgentEvidenceEnvelope.Issued(COMMAND, CHECK, AGENT, SITE,
                "192.0.2.0/24", "192.0.3.10", ISSUED_AT, ISSUED_AT.plusSeconds(30));
        reject(outside, received("192.0.3.10"), ISSUED_AT, POLICY);
        var noMac = new AgentEvidenceEnvelope.Received(COMMAND, CHECK, AGENT, SITE,
                "192.0.2.10", "invalid", 1, "192.0.2.2", "Ethernet", ISSUED.expiresAt());
        reject(ISSUED, noMac, ISSUED_AT, POLICY);
        var noLocalAddress = new AgentEvidenceEnvelope.Received(COMMAND, CHECK, AGENT, SITE,
                "192.0.2.10", "AA:BB:CC:DD:EE:01", 0, "bad", "Ethernet", ISSUED.expiresAt());
        reject(ISSUED, noLocalAddress, ISSUED_AT, POLICY);
    }

    private static AgentEvidenceEnvelope.Received received(String address) {
        return new AgentEvidenceEnvelope.Received(COMMAND, CHECK, AGENT, SITE, address,
                "AA:BB:CC:DD:EE:01", 1, "192.0.2.2", "Ethernet", ISSUED.expiresAt());
    }

    private static void reject(AgentEvidenceEnvelope.Issued issued, AgentEvidenceEnvelope.Received received,
                               Instant now, AllowedTargetPolicy policy) {
        assertThrows(AgentSecurityException.class,
                () -> AgentEvidenceEnvelope.validate(issued, received, now, policy));
    }
}
