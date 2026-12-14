package br.com.lumenet.agent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.device.AllowedTargetPolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AgentBindingService {

    // O cadastro multicliente e seus locais serão introduzidos na T-60.
    public static final UUID DEFAULT_SITE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Duration CREDENTIAL_LIFETIME = Duration.ofDays(30);
    private static final Duration COMMAND_LIFETIME = Duration.ofSeconds(30);

    private final JdbcTemplate jdbc;
    private final AllowedTargetPolicy policy;
    private final Clock clock;
    private final SecureRandom random;

    @Autowired
    public AgentBindingService(JdbcTemplate jdbc, AllowedTargetPolicy policy) {
        this(jdbc, policy, Clock.systemUTC(), new SecureRandom());
    }

    AgentBindingService(JdbcTemplate jdbc, AllowedTargetPolicy policy, Clock clock, SecureRandom random) {
        this.jdbc = jdbc;
        this.policy = policy;
        this.clock = clock;
        this.random = random;
    }

    @Transactional
    public IssuedCredential pair(AppUserRole role, String actor) {
        requireAdmin(role, actor);
        UUID id = UUID.randomUUID();
        String secret = newSecret();
        Instant now = clock.instant();
        Instant expires = now.plus(CREDENTIAL_LIFETIME);
        jdbc.update("""
                INSERT INTO agent_binding (id, site_id, credential_hash, expires_at_utc)
                VALUES (?, ?, ?, ?)
                """, id, DEFAULT_SITE, hash(secret), java.sql.Timestamp.from(expires));
        audit(id, "PAIR", actor, now);
        return new IssuedCredential(id, DEFAULT_SITE, secret, expires);
    }

    @Transactional
    public IssuedCredential renew(UUID agentId, AppUserRole role, String actor) {
        requireAdmin(role, actor);
        AgentAuthorization.Binding binding = lockBinding(agentId);
        if (binding == null || !DEFAULT_SITE.equals(binding.siteId()) || binding.revokedAt() != null) {
            throw new AgentSecurityException("Agente desconhecido ou revogado");
        }
        String secret = newSecret();
        Instant now = clock.instant();
        Instant expires = now.plus(CREDENTIAL_LIFETIME);
        jdbc.update("UPDATE agent_binding SET credential_hash = ?, expires_at_utc = ? WHERE id = ?",
                hash(secret), java.sql.Timestamp.from(expires), agentId);
        jdbc.update("""
                UPDATE agent_command SET consumed_at_utc = ?
                WHERE agent_id = ? AND consumed_at_utc IS NULL
                """, java.sql.Timestamp.from(now), agentId);
        audit(agentId, "RENEW", actor, now);
        return new IssuedCredential(agentId, binding.siteId(), secret, expires);
    }

    @Transactional
    public void revoke(UUID agentId, AppUserRole role, String actor) {
        requireAdmin(role, actor);
        AgentAuthorization.Binding binding = lockBinding(agentId);
        if (binding == null || !DEFAULT_SITE.equals(binding.siteId()) || binding.revokedAt() != null) {
            throw new AgentSecurityException("Agente desconhecido ou revogado");
        }
        Instant now = clock.instant();
        jdbc.update("UPDATE agent_binding SET revoked_at_utc = ? WHERE id = ?",
                java.sql.Timestamp.from(now), agentId);
        audit(agentId, "REVOKE", actor, now);
    }

    @Transactional
    public UUID issueCommand(UUID agentId, UUID siteId, String targetCidr) {
        AgentAuthorization.Binding binding = lockBinding(agentId);
        Instant now = clock.instant();
        if (!DEFAULT_SITE.equals(siteId) || binding == null || binding.revokedAt() != null
                || !now.isBefore(binding.expiresAt()) || !binding.siteId().equals(siteId)
                || !policy.isCidrAllowed(targetCidr)) {
            throw new AgentSecurityException("Agente, local ou alvo não autorizado");
        }
        UUID commandId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO agent_command (id, agent_id, site_id, target_cidr, expires_at_utc)
                VALUES (?, ?, ?, ?, ?)
                """, commandId, agentId, siteId, targetCidr,
                java.sql.Timestamp.from(now.plus(COMMAND_LIFETIME)));
        return commandId;
    }

    @Transactional
    public void acceptResult(UUID agentId, String credential, UUID siteId, UUID commandId) {
        if (!DEFAULT_SITE.equals(siteId)) {
            throw new AgentSecurityException("Agente ou comando inválido, expirado ou não autorizado");
        }
        AgentAuthorization.Binding binding = lockBinding(agentId);
        List<AgentAuthorization.Command> commands = jdbc.query("""
                SELECT id, agent_id, site_id, target_cidr, expires_at_utc, consumed_at_utc
                FROM agent_command WHERE id = ? FOR UPDATE
                """, (rs, row) -> new AgentAuthorization.Command(
                rs.getObject("id", UUID.class), rs.getObject("agent_id", UUID.class),
                rs.getObject("site_id", UUID.class), rs.getString("target_cidr"),
                rs.getTimestamp("expires_at_utc").toInstant(),
                rs.getTimestamp("consumed_at_utc") == null ? null
                        : rs.getTimestamp("consumed_at_utc").toInstant()), commandId);
        AgentAuthorization.Command command = commands.isEmpty() ? null : commands.getFirst();
        Instant now = clock.instant();
        byte[] presentedHash = credential == null ? null : hash(credential);
        AgentAuthorization.requireValid(binding, presentedHash, siteId, command, now);
        if (!policy.isCidrAllowed(command.targetCidr())) {
            throw new AgentSecurityException("Alvo não autorizado pela política atual");
        }
        now = clock.instant();
        AgentAuthorization.requireValid(binding, presentedHash, siteId, command, now);
        jdbc.update("UPDATE agent_command SET consumed_at_utc = ? WHERE id = ?",
                java.sql.Timestamp.from(now), commandId);
    }

    private AgentAuthorization.Binding lockBinding(UUID id) {
        List<AgentAuthorization.Binding> bindings = jdbc.query("""
                SELECT id, site_id, credential_hash, expires_at_utc, revoked_at_utc
                FROM agent_binding WHERE id = ? FOR UPDATE
                """, (rs, row) -> new AgentAuthorization.Binding(
                rs.getObject("id", UUID.class), rs.getObject("site_id", UUID.class),
                rs.getBytes("credential_hash"), rs.getTimestamp("expires_at_utc").toInstant(),
                rs.getTimestamp("revoked_at_utc") == null ? null
                        : rs.getTimestamp("revoked_at_utc").toInstant()), id);
        return bindings.isEmpty() ? null : bindings.getFirst();
    }

    private void audit(UUID agentId, String action, String actor, Instant now) {
        jdbc.update("""
                INSERT INTO agent_binding_audit (id, agent_id, site_id, action, actor, changed_at_utc)
                VALUES (?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), agentId, DEFAULT_SITE, action, actor, java.sql.Timestamp.from(now));
    }

    private static void requireAdmin(AppUserRole role, String actor) {
        if (role != AppUserRole.ADMIN || actor == null || actor.isBlank() || actor.length() > 100) {
            throw new AgentSecurityException("A operação exige ADMIN autenticado");
        }
    }

    private String newSecret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] hash(String credential) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(credential.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 não está disponível", exception);
        }
    }

    public record IssuedCredential(UUID agentId, UUID siteId, String secret, Instant expiresAt) {
        @Override
        public String toString() {
            return "IssuedCredential[agentId=" + agentId + ", siteId=" + siteId
                    + ", secret=[PROTEGIDO], expiresAt=" + expiresAt + "]";
        }
    }
}
