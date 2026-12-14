package br.com.lumenet.agent;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.device.AllowedTargetPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class AgentBindingServiceTest {

    @Test
    void administrativeOperationsRejectUntrustedRoleOrActorBeforeDatabaseAccess() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AgentBindingService service = new AgentBindingService(jdbc, mock(AllowedTargetPolicy.class),
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC), new SecureRandom());
        assertThrows(AgentSecurityException.class, () -> service.pair(AppUserRole.READER, "reader"));
        assertThrows(AgentSecurityException.class, () -> service.pair(AppUserRole.ADMIN, " "));
        assertThrows(AgentSecurityException.class,
                () -> service.renew(UUID.randomUUID(), AppUserRole.READER, "reader"));
        assertThrows(AgentSecurityException.class,
                () -> service.revoke(UUID.randomUUID(), null, "reader"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void credentialIsNotIncludedInStringRepresentation() {
        var credential = new AgentBindingService.IssuedCredential(
                UUID.randomUUID(), UUID.randomUUID(), "segredo-sintetico", Instant.now());
        assertFalse(credential.toString().contains(credential.secret()));
    }

    @Test
    void agentPolicyRejectsBlockedOrOversizedRangesEvenWithBroadLegacyPolicy() {
        AllowedTargetPolicy policy = new AllowedTargetPolicy(List.of("0.0.0.0/0"), false);
        assertTrue(policy.isCidrAllowed("192.0.2.0/24"));
        assertFalse(policy.isCidrAllowed("192.0.2.0/23"));
        assertFalse(policy.isCidrAllowed("169.254.169.254/32"));
        assertFalse(policy.isCidrAllowed("127.0.0.1/32"));
        assertFalse(policy.isCidrAllowed("invalid"));
    }
}
