package br.com.lumenet.agent;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentAuthorizationTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final UUID AGENT = UUID.randomUUID();
    private static final UUID SITE = UUID.randomUUID();
    private static final byte[] HASH = {1, 2, 3};
    private static final AgentAuthorization.Binding BINDING =
            new AgentAuthorization.Binding(AGENT, SITE, HASH, NOW.plusSeconds(60), null);
    private static final AgentAuthorization.Command COMMAND =
            new AgentAuthorization.Command(UUID.randomUUID(), AGENT, SITE, "192.0.2.0/24",
                    NOW.plusSeconds(30), null);

    @Test
    void authenticatesBindingWithoutCommandOnlyWhenCurrentAndMatching() {
        assertDoesNotThrow(() -> AgentAuthorization.requireValidBinding(BINDING, HASH, SITE, NOW));
        assertThrows(AgentSecurityException.class,
                () -> AgentAuthorization.requireValidBinding(null, HASH, SITE, NOW));
        assertThrows(AgentSecurityException.class,
                () -> AgentAuthorization.requireValidBinding(BINDING, new byte[]{9}, SITE, NOW));
        assertThrows(AgentSecurityException.class,
                () -> AgentAuthorization.requireValidBinding(BINDING, null, SITE, NOW));
        assertThrows(AgentSecurityException.class,
                () -> AgentAuthorization.requireValidBinding(BINDING, HASH, UUID.randomUUID(), NOW));
        assertThrows(AgentSecurityException.class,
                () -> AgentAuthorization.requireValidBinding(
                        new AgentAuthorization.Binding(AGENT, SITE, HASH, NOW, null), HASH, SITE, NOW));
        assertThrows(AgentSecurityException.class,
                () -> AgentAuthorization.requireValidBinding(
                        new AgentAuthorization.Binding(AGENT, SITE, HASH, NOW.plusSeconds(60), NOW),
                        HASH, SITE, NOW));
    }

    @Test
    void acceptsOnlyCurrentMatchingBindingAndCommand() {
        assertDoesNotThrow(() -> AgentAuthorization.requireValid(BINDING, HASH, SITE, COMMAND, NOW));
        assertRejected(null, HASH, SITE, COMMAND, NOW);
        assertRejected(BINDING, new byte[]{9}, SITE, COMMAND, NOW);
        assertRejected(BINDING, null, SITE, COMMAND, NOW);
        assertRejected(BINDING, HASH, UUID.randomUUID(), COMMAND, NOW);
        assertRejected(BINDING, HASH, SITE, null, NOW);
        assertRejected(BINDING, HASH, SITE, new AgentAuthorization.Command(
                COMMAND.id(), UUID.randomUUID(), SITE, COMMAND.targetCidr(), COMMAND.expiresAt(), null), NOW);
        assertRejected(BINDING, HASH, SITE, new AgentAuthorization.Command(
                COMMAND.id(), AGENT, UUID.randomUUID(), COMMAND.targetCidr(), COMMAND.expiresAt(), null), NOW);
    }

    @Test
    void rejectsRevokedExpiredAndReplayedRequestsAtExactBoundary() {
        assertRejected(new AgentAuthorization.Binding(AGENT, SITE, HASH, NOW.plusSeconds(60), NOW),
                HASH, SITE, COMMAND, NOW);
        assertRejected(new AgentAuthorization.Binding(AGENT, SITE, HASH, NOW, null),
                HASH, SITE, COMMAND, NOW);
        assertRejected(BINDING, HASH, SITE, COMMAND, COMMAND.expiresAt());
        assertRejected(BINDING, HASH, SITE, new AgentAuthorization.Command(
                COMMAND.id(), AGENT, SITE, COMMAND.targetCidr(), COMMAND.expiresAt(), NOW), NOW);
    }

    private void assertRejected(AgentAuthorization.Binding binding, byte[] hash, UUID site,
                                AgentAuthorization.Command command, Instant now) {
        assertThrows(AgentSecurityException.class,
                () -> AgentAuthorization.requireValid(binding, hash, site, command, now));
    }
}
