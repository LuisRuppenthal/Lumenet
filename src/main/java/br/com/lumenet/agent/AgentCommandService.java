package br.com.lumenet.agent;

import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import br.com.lumenet.device.AllowedTargetPolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AgentCommandService {
    private final AgentBindingService bindings;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Autowired
    public AgentCommandService(AgentBindingService bindings, JdbcTemplate jdbc) {
        this(bindings, jdbc, Clock.systemUTC());
    }

    AgentCommandService(AgentBindingService bindings, JdbcTemplate jdbc, Clock clock) {
        this.bindings = bindings;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public Optional<Command> claimNext(UUID agentId, UUID siteId, String credential) {
        AgentAuthorization.Binding binding = bindings.lockAuthenticated(agentId, siteId, credential);
        Instant searchedAt = now();
        List<StoredCommand> commands = jdbc.query("""
                SELECT id, agent_id, site_id, target_cidr, issued_at_utc, expires_at_utc,
                       consumed_at_utc, check_id, target_ipv4, dispatched_at_utc, dispatch_credential_hash
                FROM agent_command
                WHERE agent_id = ? AND site_id = ? AND consumed_at_utc IS NULL
                  AND dispatched_at_utc IS NULL AND check_id IS NOT NULL AND target_ipv4 IS NOT NULL
                  AND issued_at_utc <= ? AND expires_at_utc > ?
                ORDER BY issued_at_utc, id LIMIT 1 FOR UPDATE
                """, AgentCommandService::mapCommand, agentId, siteId,
                Timestamp.from(searchedAt), Timestamp.from(searchedAt));
        if (commands.isEmpty()) {
            AgentAuthorization.requireValidBinding(binding, binding.credentialHash(), siteId, now());
            return Optional.empty();
        }
        StoredCommand command = commands.getFirst();
        AllowedTargetPolicy policy = bindings.lockPolicy();
        Instant dispatchedAt = now();
        if (dispatchedAt.isBefore(searchedAt)) {
            throw invalid();
        }
        validate(binding, siteId, command, dispatchedAt, policy);
        jdbc.update("""
                UPDATE agent_command SET dispatched_at_utc = ?, dispatch_credential_hash = ?
                WHERE id = ?
                """, Timestamp.from(dispatchedAt), binding.credentialHash(), command.issued().commandId());
        Instant completedAt = now();
        if (completedAt.isBefore(dispatchedAt)) {
            throw invalid();
        }
        validate(binding, siteId, command, completedAt, policy);
        return Optional.of(Command.from(command.issued()));
    }

    @Transactional
    public void acceptFailure(UUID agentId, UUID siteId, String credential, UUID commandId,
                              Instant commandExpiresAt, FailureOutcome outcome) {
        AgentAuthorization.Binding binding = bindings.lockAuthenticated(agentId, siteId, credential);
        if (commandId == null || commandExpiresAt == null || outcome == null) {
            throw invalid();
        }
        List<StoredCommand> commands = jdbc.query("""
                SELECT id, agent_id, site_id, target_cidr, issued_at_utc, expires_at_utc,
                       consumed_at_utc, check_id, target_ipv4, dispatched_at_utc, dispatch_credential_hash
                FROM agent_command WHERE id = ? FOR UPDATE
                """, AgentCommandService::mapCommand, commandId);
        if (commands.isEmpty()) {
            throw invalid();
        }
        StoredCommand command = commands.getFirst();
        AllowedTargetPolicy policy = bindings.lockPolicy();
        Instant receivedAt = now();
        if (command.dispatchedAt() == null || command.dispatchCredentialHash() == null
                || !MessageDigest.isEqual(binding.credentialHash(), command.dispatchCredentialHash())
                || !commandExpiresAt.equals(command.issued().expiresAt())
                || receivedAt.isBefore(command.dispatchedAt())) {
            throw invalid();
        }
        validate(binding, siteId, command, receivedAt, policy);
        jdbc.update("""
                INSERT INTO agent_command_failure (command_id, outcome, received_at_utc)
                VALUES (?, ?, ?)
                """, commandId, outcome.name(), Timestamp.from(receivedAt));
        jdbc.update("""
                UPDATE agent_command SET received_at_utc = ?, consumed_at_utc = ? WHERE id = ?
                """, Timestamp.from(receivedAt), Timestamp.from(receivedAt), commandId);
        Instant completedAt = now();
        if (completedAt.isBefore(receivedAt)) {
            throw invalid();
        }
        validate(binding, siteId, command, completedAt, policy);
    }

    private static void validate(AgentAuthorization.Binding binding, UUID siteId, StoredCommand command,
                                 Instant now, AllowedTargetPolicy policy) {
        AgentAuthorization.requireValid(binding, binding.credentialHash(), siteId, command.authorization(), now);
        var issued = command.issued();
        AgentEvidenceEnvelope.validate(issued, new AgentEvidenceEnvelope.Received(issued.commandId(),
                issued.checkId(), issued.agentId(), issued.siteId(), issued.address(), "validação",
                issued.expiresAt()), now, policy);
    }

    private static StoredCommand mapCommand(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        UUID id = rs.getObject("id", UUID.class);
        UUID agentId = rs.getObject("agent_id", UUID.class);
        UUID siteId = rs.getObject("site_id", UUID.class);
        String cidr = rs.getString("target_cidr");
        Instant expires = instant(rs.getTimestamp("expires_at_utc"));
        var authorization = new AgentAuthorization.Command(id, agentId, siteId, cidr, expires,
                instant(rs.getTimestamp("consumed_at_utc")));
        var issued = new AgentEvidenceEnvelope.Issued(id, rs.getObject("check_id", UUID.class),
                agentId, siteId, cidr, rs.getString("target_ipv4"),
                instant(rs.getTimestamp("issued_at_utc")), expires);
        return new StoredCommand(authorization, issued, instant(rs.getTimestamp("dispatched_at_utc")),
                rs.getBytes("dispatch_credential_hash"));
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static AgentSecurityException invalid() {
        return new AgentSecurityException("Agente ou comando inválido, expirado ou não autorizado");
    }

    public enum FailureOutcome {
        UNAVAILABLE, REJECTED
    }

    public record Command(String type, UUID commandId, UUID checkId, UUID agentId, UUID siteId,
                          String targetCidr, String address, Instant issuedAt, Instant expiresAt) {
        private static Command from(AgentEvidenceEnvelope.Issued issued) {
            return new Command("IDENTITY_EVIDENCE", issued.commandId(), issued.checkId(), issued.agentId(),
                    issued.siteId(), issued.targetCidr(), issued.address(), issued.issuedAt(), issued.expiresAt());
        }
    }

    private record StoredCommand(AgentAuthorization.Command authorization, AgentEvidenceEnvelope.Issued issued,
                                 Instant dispatchedAt, byte[] dispatchCredentialHash) {
    }
}
