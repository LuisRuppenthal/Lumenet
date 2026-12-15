package br.com.lumenet.agent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.device.AllowedTargetPolicy;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AgentBindingService {

    // O cadastro multicliente e seus locais serão introduzidos na T-60.
    public static final UUID DEFAULT_SITE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Duration PAIRING_LIFETIME = Duration.ofMinutes(5);
    private static final Duration CREDENTIAL_LIFETIME = Duration.ofDays(30);
    private static final Duration COMMAND_LIFETIME = Duration.ofSeconds(30);

    private final JdbcTemplate jdbc;
    private final AllowedTargetPolicy policy;
    private final Clock clock;
    private final SecureRandom random;

    @PersistenceContext
    private EntityManager entityManager;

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
        return createBinding(actor);
    }

    @Transactional
    public PairingCode createPairingCode(AppUserRole role, String actor) {
        requireAdmin(role, actor);
        String code = newSecret();
        Instant expires = clock.instant().plus(PAIRING_LIFETIME);
        jdbc.update("""
                INSERT INTO agent_pairing_code (code_hash, site_id, actor, expires_at_utc)
                VALUES (?, ?, ?, ?)
                """, hash(code), DEFAULT_SITE, actor, java.sql.Timestamp.from(expires));
        return new PairingCode(code, expires);
    }

    @Transactional
    public IssuedCredential redeemPairingCode(String code) {
        if (code == null || !code.matches("[A-Za-z0-9_-]{43}")) {
            throw new AgentSecurityException("Código de pareamento inválido ou expirado");
        }
        List<PairingRecord> codes = jdbc.query("""
                DELETE FROM agent_pairing_code
                WHERE code_hash = ? AND site_id = ? AND expires_at_utc > ?
                RETURNING actor, expires_at_utc
                """, (rs, row) -> new PairingRecord(rs.getString("actor"),
                rs.getTimestamp("expires_at_utc").toInstant()), hash(code), DEFAULT_SITE,
                java.sql.Timestamp.from(clock.instant()));
        if (codes.isEmpty() || !clock.instant().isBefore(codes.getFirst().expiresAt())) {
            throw new AgentSecurityException("Código de pareamento inválido ou expirado");
        }
        IssuedCredential issued = createBinding(codes.getFirst().actor());
        if (!clock.instant().isBefore(codes.getFirst().expiresAt())) {
            throw new AgentSecurityException("Código de pareamento inválido ou expirado");
        }
        return issued;
    }

    private IssuedCredential createBinding(String actor) {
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
    public PairingCode createRenewalCode(UUID agentId, AppUserRole role, String actor) {
        requireAdmin(role, actor);
        AgentAuthorization.Binding binding = lockBinding(agentId);
        if (binding == null || !DEFAULT_SITE.equals(binding.siteId()) || binding.revokedAt() != null) {
            throw new AgentSecurityException("Agente desconhecido ou revogado");
        }
        String code = newSecret();
        Instant expires = clock.instant().plus(PAIRING_LIFETIME);
        jdbc.update("DELETE FROM agent_renewal_code WHERE agent_id = ?", agentId);
        jdbc.update("""
                INSERT INTO agent_renewal_code
                    (code_hash, agent_id, site_id, credential_hash, actor, expires_at_utc)
                VALUES (?, ?, ?, ?, ?, ?)
                """, hash(code), agentId, binding.siteId(), binding.credentialHash(), actor,
                java.sql.Timestamp.from(expires));
        return new PairingCode(code, expires);
    }

    @Transactional
    public IssuedCredential redeemRenewalCode(UUID agentId, UUID siteId, String credential, String code) {
        if (agentId == null || !DEFAULT_SITE.equals(siteId)
                || credential == null || !credential.matches("[A-Za-z0-9_-]{43}")
                || code == null || !code.matches("[A-Za-z0-9_-]{43}")) {
            throw new AgentSecurityException("Código ou credencial de agente inválida");
        }
        AgentAuthorization.Binding binding = lockBinding(agentId);
        if (binding == null || binding.revokedAt() != null || !siteId.equals(binding.siteId())
                || !MessageDigest.isEqual(binding.credentialHash(), hash(credential))) {
            throw new AgentSecurityException("Código ou credencial de agente inválida");
        }
        List<RenewalRecord> codes = jdbc.query("""
                DELETE FROM agent_renewal_code
                WHERE code_hash = ? AND agent_id = ? AND site_id = ? AND expires_at_utc > ?
                RETURNING actor, credential_hash, expires_at_utc
                """, (rs, row) -> new RenewalRecord(rs.getString("actor"), rs.getBytes("credential_hash"),
                rs.getTimestamp("expires_at_utc").toInstant()), hash(code), agentId, siteId,
                java.sql.Timestamp.from(clock.instant()));
        if (codes.isEmpty() || !clock.instant().isBefore(codes.getFirst().expiresAt())
                || !MessageDigest.isEqual(binding.credentialHash(), codes.getFirst().credentialHash())) {
            throw new AgentSecurityException("Código ou credencial de agente inválida");
        }
        IssuedCredential renewed = renew(agentId, AppUserRole.ADMIN, codes.getFirst().actor());
        if (!clock.instant().isBefore(codes.getFirst().expiresAt())) {
            throw new AgentSecurityException("Código ou credencial de agente inválida");
        }
        return renewed;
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

    @Transactional(propagation = Propagation.MANDATORY)
    AgentAuthorization.Binding lockAuthenticated(UUID agentId, UUID siteId, String credential) {
        if (agentId == null || !DEFAULT_SITE.equals(siteId)
                || credential == null || !credential.matches("[A-Za-z0-9_-]{43}")) {
            throw new AgentSecurityException("Agente ou credencial inválida, expirada ou não autorizada");
        }
        AgentAuthorization.Binding binding = lockBinding(agentId);
        AgentAuthorization.requireValidBinding(binding, hash(credential), siteId, clock.instant());
        return binding;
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
    public AgentEvidenceEnvelope.Issued issueEvidenceCommand(
            UUID agentId, UUID siteId, UUID checkId, String address, String targetCidr) {
        AgentAuthorization.Binding binding = lockBinding(agentId);
        AllowedTargetPolicy lockedPolicy = lockPolicy();
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (binding == null || binding.revokedAt() != null || !now.isBefore(binding.expiresAt())
                || !DEFAULT_SITE.equals(siteId) || !siteId.equals(binding.siteId())) {
            throw new AgentSecurityException("Agente, local ou alvo não autorizado");
        }
        var issued = new AgentEvidenceEnvelope.Issued(UUID.randomUUID(), checkId, agentId, siteId,
                targetCidr, address, now, now.plus(COMMAND_LIFETIME));
        AgentEvidenceEnvelope.validate(issued, new AgentEvidenceEnvelope.Received(
                issued.commandId(), checkId, agentId, siteId, address, "emissão", issued.expiresAt()),
                now, lockedPolicy);
        jdbc.update("""
                INSERT INTO agent_command
                    (id, agent_id, site_id, target_cidr, issued_at_utc, expires_at_utc, check_id, target_ipv4)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, issued.commandId(), agentId, siteId, targetCidr, java.sql.Timestamp.from(now),
                java.sql.Timestamp.from(issued.expiresAt()), checkId, address);
        return issued;
    }

    /**
     * The operation must only write through the same transactional data source;
     * it must not perform remote or other irreversible side effects.
     */
    @Transactional
    public void acceptEvidence(String credential, AgentEvidenceEnvelope.Received received,
                               Consumer<AgentEvidenceEnvelope.Validated> operation) {
        Instant receivedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (received == null || operation == null || received.agentId() == null
                || received.commandId() == null || !DEFAULT_SITE.equals(received.siteId())
                || credential == null || !credential.matches("[A-Za-z0-9_-]{43}")) {
            throw new AgentSecurityException("Agente ou comando inválido, expirado ou não autorizado");
        }
        AgentAuthorization.Binding binding = lockBinding(received.agentId());
        EvidenceCommand command = lockEvidenceCommand(received.commandId());
        byte[] presentedHash = credential == null ? null : hash(credential);
        Instant now = clock.instant();
        AgentAuthorization.requireValid(binding, presentedHash, received.siteId(),
                command == null ? null : command.authorization(), now);
        AllowedTargetPolicy lockedPolicy = lockPolicy();
        now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (now.isBefore(receivedAt)) {
            throw new AgentSecurityException("Relógio do servidor inválido");
        }
        AgentAuthorization.requireValid(binding, presentedHash, received.siteId(), command.authorization(), now);
        AgentEvidenceEnvelope.validate(command.issued(), received, receivedAt, lockedPolicy);
        AgentEvidenceEnvelope.Validated checked =
                AgentEvidenceEnvelope.validate(command.issued(), received, now, lockedPolicy);
        AgentEvidenceEnvelope.Validated validated = new AgentEvidenceEnvelope.Validated(
                command.issued().issuedAt(), receivedAt, now, checked.maximumAge());
        jdbc.update("UPDATE agent_command SET received_at_utc = ?, consumed_at_utc = ? WHERE id = ?",
                java.sql.Timestamp.from(receivedAt), java.sql.Timestamp.from(now), received.commandId());
        operation.accept(validated);
        entityManager.flush();
        binding = lockBinding(received.agentId());
        EvidenceCommand consumed = lockEvidenceCommand(received.commandId());
        lockedPolicy = lockPolicy();
        if (consumed == null || !command.issued().equals(consumed.issued())
                || !now.equals(consumed.authorization().consumedAt())
                || !receivedAt.equals(consumed.receivedAt())) {
            throw new AgentSecurityException("O comando foi alterado durante a operação");
        }
        now = clock.instant();
        if (now.isBefore(validated.validatedAt())) {
            throw new AgentSecurityException("Relógio do servidor inválido");
        }
        AgentAuthorization.requireValid(binding, presentedHash, received.siteId(), command.authorization(), now);
        AgentEvidenceEnvelope.validate(command.issued(), received, now, lockedPolicy);
    }

    private EvidenceCommand lockEvidenceCommand(UUID commandId) {
        List<EvidenceCommand> commands = jdbc.query("""
                SELECT id, agent_id, site_id, target_cidr, issued_at_utc, expires_at_utc,
                       consumed_at_utc, received_at_utc, check_id, target_ipv4
                FROM agent_command WHERE id = ? FOR UPDATE
                """, (rs, row) -> {
            Instant issuedAt = rs.getTimestamp("issued_at_utc") == null ? null
                    : rs.getTimestamp("issued_at_utc").toInstant();
            Instant receivedAt = rs.getTimestamp("received_at_utc") == null ? null
                    : rs.getTimestamp("received_at_utc").toInstant();
            Instant expiresAt = rs.getTimestamp("expires_at_utc").toInstant();
            Instant consumedAt = rs.getTimestamp("consumed_at_utc") == null ? null
                    : rs.getTimestamp("consumed_at_utc").toInstant();
            UUID id = rs.getObject("id", UUID.class);
            UUID agent = rs.getObject("agent_id", UUID.class);
            UUID site = rs.getObject("site_id", UUID.class);
            String cidr = rs.getString("target_cidr");
            return new EvidenceCommand(
                    new AgentAuthorization.Command(id, agent, site, cidr, expiresAt, consumedAt),
                    new AgentEvidenceEnvelope.Issued(id, rs.getObject("check_id", UUID.class),
                            agent, site, cidr, rs.getString("target_ipv4"), issuedAt, expiresAt), receivedAt);
        }, commandId);
        return commands.isEmpty() ? null : commands.getFirst();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    AllowedTargetPolicy lockPolicy() {
        List<String> cidrs = jdbc.query("SELECT cidr FROM allowed_target_cidr FOR SHARE",
                (rs, row) -> rs.getString("cidr"));
        // Agent operations never inherit the development loopback exception.
        return new AllowedTargetPolicy(cidrs, false);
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

    public record PairingCode(String code, Instant expiresAt) {
        @Override
        public String toString() {
            return "PairingCode[code=[PROTEGIDO], expiresAt=" + expiresAt + "]";
        }
    }

    private record PairingRecord(String actor, Instant expiresAt) {
    }

    private record RenewalRecord(String actor, byte[] credentialHash, Instant expiresAt) {
    }

    private record EvidenceCommand(AgentAuthorization.Command authorization, AgentEvidenceEnvelope.Issued issued,
                                   Instant receivedAt) {
    }
}
