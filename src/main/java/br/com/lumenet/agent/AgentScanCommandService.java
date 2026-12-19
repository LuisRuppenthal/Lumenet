package br.com.lumenet.agent;

import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.device.AllowedTargetPolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AgentScanCommandService {
    private static final Duration COMMAND_LIFETIME = Duration.ofSeconds(30);

    private final AgentBindingService bindings;
    private final AgentScanCoordinator coordinator;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Autowired
    public AgentScanCommandService(AgentBindingService bindings, AgentScanCoordinator coordinator,
                                   JdbcTemplate jdbc) {
        this(bindings, coordinator, jdbc, Clock.systemUTC());
    }

    AgentScanCommandService(AgentBindingService bindings, AgentScanCoordinator coordinator,
                            JdbcTemplate jdbc, Clock clock) {
        this.bindings = Objects.requireNonNull(bindings);
        this.coordinator = Objects.requireNonNull(coordinator);
        this.jdbc = Objects.requireNonNull(jdbc);
        this.clock = Objects.requireNonNull(clock);
    }

    @Transactional
    public Issued issue(UUID agentId, String targetCidr, AppUserRole role, String actor) {
        if (role != AppUserRole.ADMIN || actor == null || actor.isBlank() || actor.length() > 100) {
            throw new AgentAccessDeniedException("A operação exige ADMIN autenticado");
        }
        AgentAuthorization.Binding binding = bindings.lockBinding(agentId);
        Instant now = now();
        if (binding == null || binding.revokedAt() != null || !now.isBefore(binding.expiresAt())
                || !AgentBindingService.DEFAULT_SITE.equals(binding.siteId())) {
            throw new AgentSecurityException("Agente, local ou alvo não autorizado");
        }
        AllowedTargetPolicy policy = bindings.lockPolicy();
        if (targetCidr == null || !policy.isCidrAllowed(targetCidr)) {
            throw new AgentSecurityException("Agente, local ou alvo não autorizado");
        }

        UUID commandId = UUID.randomUUID();
        Instant expires = now.plus(COMMAND_LIFETIME);
        jdbc.update("""
                INSERT INTO agent_scan_command
                    (id, agent_id, site_id, target_cidr, requested_by, issued_at_utc, expires_at_utc)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, commandId, agentId, binding.siteId(), targetCidr, actor,
                Timestamp.from(now), Timestamp.from(expires));
        coordinator.reserveInTransaction(binding.siteId(), commandId);
        Instant validatedAt = now();
        AgentAuthorization.requireValidBinding(binding, binding.credentialHash(), binding.siteId(), validatedAt);
        if (validatedAt.isBefore(now) || !validatedAt.isBefore(expires)) {
            throw invalid();
        }
        return new Issued(commandId, agentId, binding.siteId(), targetCidr, now, expires);
    }

    @Transactional(readOnly = true)
    public ScanStatus status(UUID agentId, UUID commandId) {
        List<ScanStatus> results = jdbc.query("""
                SELECT id, dispatched_at_utc, result_received_at_utc, complete, candidate_count, reason,
                       finished_at_utc FROM agent_scan_command WHERE id = ? AND agent_id = ?
                """, (rs, row) -> {
                    Instant dispatched = instant(rs.getTimestamp("dispatched_at_utc"));
                    Instant received = instant(rs.getTimestamp("result_received_at_utc"));
                    Instant finished = instant(rs.getTimestamp("finished_at_utc"));
                    String state = finished != null ? "FINISHED" : received != null ? "STOPPING"
                            : dispatched != null ? "RUNNING" : "PENDING";
                    return new ScanStatus(rs.getObject("id", UUID.class), state,
                            rs.getObject("complete", Boolean.class),
                            rs.getObject("candidate_count", Integer.class), rs.getString("reason"), finished);
                }, commandId, agentId);
        if (results.isEmpty()) {
            throw invalid();
        }
        return results.getFirst();
    }

    @Transactional
    public Optional<Command> claimNext(UUID agentId, UUID siteId, String credential) {
        AgentAuthorization.Binding binding = bindings.lockAuthenticated(agentId, siteId, credential);
        Instant searchedAt = now();
        List<StoredCommand> commands = jdbc.query("""
                SELECT id, agent_id, site_id, target_cidr, issued_at_utc, expires_at_utc,
                       dispatched_at_utc, dispatch_credential_hash, result_received_at_utc
                FROM agent_scan_command
                WHERE agent_id = ? AND site_id = ? AND dispatched_at_utc IS NULL
                  AND result_received_at_utc IS NULL AND issued_at_utc <= ?
                ORDER BY issued_at_utc, id LIMIT 1 FOR UPDATE
                """, AgentScanCommandService::mapCommand, agentId, siteId,
                Timestamp.from(searchedAt));
        if (commands.isEmpty()) {
            Instant checkedAt = now();
            AgentAuthorization.requireValidBinding(binding, binding.credentialHash(), siteId, checkedAt);
            if (checkedAt.isBefore(searchedAt)) {
                throw invalid();
            }
            return Optional.empty();
        }

        StoredCommand command = commands.getFirst();
        AllowedTargetPolicy policy = bindings.lockPolicy();
        if (!isReserved(siteId, command.commandId())) {
            throw invalid();
        }
        if (!searchedAt.isBefore(command.expiresAt()) || !policy.isCidrAllowed(command.targetCidr())) {
            coordinator.finishInTransaction(siteId, command.commandId());
            jdbc.update("""
                    UPDATE agent_scan_command SET result_received_at_utc = ?, complete = FALSE,
                        candidate_count = 0, reason = ?, finished_at_utc = ?
                    WHERE id = ?
                    """, Timestamp.from(searchedAt), !searchedAt.isBefore(command.expiresAt())
                    ? "Comando expirado antes da entrega" : "Política de alvos alterada antes da entrega",
                    Timestamp.from(searchedAt), command.commandId());
            Instant validatedAt = now();
            AgentAuthorization.requireValidBinding(binding, binding.credentialHash(), siteId, validatedAt);
            if (validatedAt.isBefore(searchedAt)) {
                throw invalid();
            }
            return Optional.empty();
        }
        Instant dispatchedAt = now();
        if (dispatchedAt.isBefore(searchedAt) || !dispatchedAt.isBefore(command.expiresAt())) {
            throw invalid();
        }
        jdbc.update("""
                UPDATE agent_scan_command SET dispatched_at_utc = ?, dispatch_credential_hash = ?
                WHERE id = ?
                """, Timestamp.from(dispatchedAt), binding.credentialHash(), command.commandId());
        Instant validatedAt = now();
        AgentAuthorization.requireValidBinding(binding, binding.credentialHash(), siteId, validatedAt);
        if (validatedAt.isBefore(dispatchedAt) || !validatedAt.isBefore(command.expiresAt())) {
            throw invalid();
        }
        return Optional.of(new Command("IPV4_SCAN", command.commandId(), agentId, siteId, command.targetCidr(),
                command.issuedAt(), command.expiresAt()));
    }

    @Transactional
    public void acceptResult(UUID agentId, UUID siteId, String credential, UUID commandId,
                            Instant commandExpiresAt, boolean complete, int candidateCount, String reason) {
        AgentAuthorization.Binding binding = bindings.lockAuthenticated(agentId, siteId, credential);
        if (commandId == null || commandExpiresAt == null || candidateCount < 0 || candidateCount > 256
                || reason != null && reason.length() > 300
                || !complete && (reason == null || reason.isBlank() || candidateCount != 0)
                || complete && reason != null) {
            throw invalid();
        }
        StoredCommand command = lockCommand(commandId);
        Instant receivedAt = now();
        if (command == null || !agentId.equals(command.agentId()) || !siteId.equals(command.siteId())
                || command.dispatchedAt() == null || command.dispatchCredentialHash() == null
                || !MessageDigest.isEqual(binding.credentialHash(), command.dispatchCredentialHash())
                || !command.expiresAt().equals(commandExpiresAt) || receivedAt.isBefore(command.dispatchedAt())) {
            throw invalid();
        }
        if (command.resultReceivedAt() != null) {
            List<Boolean> matching = jdbc.query("""
                    SELECT complete = ? AND candidate_count = ? AND reason IS NOT DISTINCT FROM ? AS matches
                    FROM agent_scan_command WHERE id = ?
                    """, (rs, row) -> rs.getBoolean("matches"), complete, candidateCount, reason, commandId);
            if (!matching.isEmpty() && matching.getFirst()) {
                return;
            }
            throw invalid();
        }
        if (!receivedAt.isBefore(command.expiresAt())) {
            throw invalid();
        }
        AllowedTargetPolicy policy = bindings.lockPolicy();
        if (!policy.isCidrAllowed(command.targetCidr())) {
            complete = false;
            candidateCount = 0;
            reason = "Política de alvos alterada durante a busca";
        }
        jdbc.update("""
                UPDATE agent_scan_command
                SET result_received_at_utc = ?, complete = ?, candidate_count = ?, reason = ?
                WHERE id = ?
                """, Timestamp.from(receivedAt), complete, candidateCount, reason, commandId);
        Instant validatedAt = now();
        AgentAuthorization.requireValidBinding(binding, binding.credentialHash(), siteId, validatedAt);
        if (validatedAt.isBefore(receivedAt) || !validatedAt.isBefore(command.expiresAt())) {
            throw invalid();
        }
    }

    @Transactional
    public void finish(UUID agentId, UUID siteId, String credential, UUID commandId) {
        AgentAuthorization.Binding binding = bindings.lockAuthenticated(agentId, siteId, credential);
        StoredCommand command = lockCommand(commandId);
        if (command == null || !agentId.equals(command.agentId()) || !siteId.equals(command.siteId())
                || command.dispatchedAt() == null || command.dispatchCredentialHash() == null
                || command.resultReceivedAt() == null
                || !MessageDigest.isEqual(binding.credentialHash(), command.dispatchCredentialHash())) {
            throw invalid();
        }
        if (command.finishedAt() != null) {
            return;
        }
        coordinator.finishInTransaction(siteId, commandId);
        Instant finishedAt = now();
        if (finishedAt.isBefore(command.dispatchedAt())) {
            throw new AgentSecurityException("Relógio do servidor inválido");
        }
        jdbc.update("UPDATE agent_scan_command SET finished_at_utc = ? WHERE id = ?",
                Timestamp.from(finishedAt), commandId);
    }

    private boolean isReserved(UUID siteId, UUID commandId) {
        List<UUID> reservations = jdbc.query("""
                SELECT active_command_id FROM agent_scan_coordination
                WHERE site_id = ? FOR SHARE
                """, (rs, row) -> rs.getObject("active_command_id", UUID.class), siteId);
        return !reservations.isEmpty() && commandId.equals(reservations.getFirst());
    }

    private StoredCommand lockCommand(UUID commandId) {
        List<StoredCommand> commands = jdbc.query("""
                SELECT id, agent_id, site_id, target_cidr, issued_at_utc, expires_at_utc,
                       dispatched_at_utc, dispatch_credential_hash, result_received_at_utc
                FROM agent_scan_command WHERE id = ? FOR UPDATE
                """, AgentScanCommandService::mapCommand, commandId);
        if (commands.isEmpty()) {
            return null;
        }
        StoredCommand command = commands.getFirst();
        List<Timestamp> finished = jdbc.query("""
                SELECT finished_at_utc FROM agent_scan_command WHERE id = ?
                """, (rs, row) -> rs.getTimestamp("finished_at_utc"), commandId);
        Timestamp finishedAt = finished.isEmpty() ? null : finished.getFirst();
        return new StoredCommand(command.commandId(), command.agentId(), command.siteId(), command.targetCidr(),
                command.issuedAt(), command.expiresAt(), command.dispatchedAt(), command.dispatchCredentialHash(),
                command.resultReceivedAt(), instant(finishedAt));
    }

    private static StoredCommand mapCommand(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new StoredCommand(rs.getObject("id", UUID.class), rs.getObject("agent_id", UUID.class),
                rs.getObject("site_id", UUID.class), rs.getString("target_cidr"),
                instant(rs.getTimestamp("issued_at_utc")), instant(rs.getTimestamp("expires_at_utc")),
                instant(rs.getTimestamp("dispatched_at_utc")), rs.getBytes("dispatch_credential_hash"),
                instant(rs.getTimestamp("result_received_at_utc")), null);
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

    public record Issued(UUID commandId, UUID agentId, UUID siteId, String targetCidr,
                         Instant issuedAt, Instant expiresAt) {
    }

    public record Command(String type, UUID commandId, UUID agentId, UUID siteId, String targetCidr,
                         Instant issuedAt, Instant expiresAt) {
    }

    public record ScanStatus(UUID commandId, String state, Boolean complete, Integer candidateCount,
                             String reason, Instant finishedAt) {
    }

    private record StoredCommand(UUID commandId, UUID agentId, UUID siteId, String targetCidr,
                                 Instant issuedAt, Instant expiresAt, Instant dispatchedAt,
                                 byte[] dispatchCredentialHash, Instant resultReceivedAt, Instant finishedAt) {
    }
}
