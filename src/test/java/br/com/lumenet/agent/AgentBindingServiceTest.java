package br.com.lumenet.agent;

import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.device.AllowedTargetPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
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
                () -> service.createPairingCode(AppUserRole.READER, "reader"));
        assertThrows(AgentSecurityException.class,
                () -> service.createRenewalCode(UUID.randomUUID(), AppUserRole.READER, "reader"));
        assertThrows(AgentSecurityException.class, () -> service.redeemPairingCode(null));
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
        var code = new AgentBindingService.PairingCode("codigo-sintetico", Instant.now());
        assertFalse(code.toString().contains(code.code()));
    }

    @Test
    void rejectsCodeThatExpiresWhileWaitingForDatabase() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Clock clock = mock(Clock.class);
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        when(clock.instant()).thenReturn(now, now.plusSeconds(2));
        ResultSet row = mock(ResultSet.class);
        when(row.getString("actor")).thenReturn("admin");
        when(row.getTimestamp("expires_at_utc")).thenReturn(Timestamp.from(now.plusSeconds(1)));
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),
                any(), any(), any())).thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row, 0));
                });
        AgentBindingService service = new AgentBindingService(
                jdbc, mock(AllowedTargetPolicy.class), clock, new SecureRandom());

        assertThrows(AgentSecurityException.class, () -> service.redeemPairingCode("A".repeat(43)));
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
