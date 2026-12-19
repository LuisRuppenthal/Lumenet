package br.com.lumenet.agent;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Coordinates reservations, not authorization or scan execution. Callers must
 * authenticate the command and revalidate the current policy independently.
 */
@Service
public class AgentScanCoordinator {
    private static final Duration MIN_INTERVAL = Duration.ofMinutes(1);

    private final JdbcTemplate jdbc;

    public AgentScanCoordinator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reserve(UUID siteId, UUID commandId) {
        reserveLocked(siteId, commandId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void reserveInTransaction(UUID siteId, UUID commandId) {
        reserveLocked(siteId, commandId);
    }

    private void reserveLocked(UUID siteId, UUID commandId) {
        Objects.requireNonNull(siteId);
        Objects.requireNonNull(commandId);
        jdbc.update("""
                INSERT INTO agent_scan_coordination (site_id) VALUES (?)
                ON CONFLICT (site_id) DO NOTHING
                """, siteId);
        State state = lock(siteId);
        Instant now = databaseTime();
        if (state.activeCommandId() != null) {
            throw new AgentSecurityException("Já existe uma busca ativa neste local");
        }
        // Waiting from completion rather than reservation also covers delayed dispatch.
        if (state.finishedAt() != null
                && (now.isBefore(state.finishedAt())
                || Duration.between(state.finishedAt(), now).compareTo(MIN_INTERVAL) < 0)) {
            throw new AgentSecurityException("A busca neste local está sujeita ao intervalo mínimo");
        }
        jdbc.update("""
                UPDATE agent_scan_coordination SET active_command_id = ?, started_at_utc = ?
                WHERE site_id = ?
                """, commandId, Timestamp.from(now), siteId);
    }

    /**
     * Only call after every probe has actually stopped. A timeout, disconnect,
     * or cancellation request alone is not proof that native work stopped.
     * Reservations deliberately survive failures and restarts.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finish(UUID siteId, UUID commandId) {
        finishLocked(siteId, commandId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void finishInTransaction(UUID siteId, UUID commandId) {
        finishLocked(siteId, commandId);
    }

    private void finishLocked(UUID siteId, UUID commandId) {
        Objects.requireNonNull(siteId);
        Objects.requireNonNull(commandId);
        var states = jdbc.query("""
                SELECT active_command_id, started_at_utc, finished_at_utc
                FROM agent_scan_coordination WHERE site_id = ? FOR UPDATE
                """, (rs, row) -> new State(rs.getObject("active_command_id", UUID.class),
                instant(rs.getTimestamp("started_at_utc")), instant(rs.getTimestamp("finished_at_utc"))), siteId);
        if (states.isEmpty() || !commandId.equals(states.getFirst().activeCommandId())) {
            throw new AgentSecurityException("Busca ativa não corresponde ao local e comando");
        }
        State state = states.getFirst();
        Instant now = databaseTime();
        if (now.isBefore(state.startedAt())) {
            throw new AgentSecurityException("Relógio do banco de dados inválido");
        }
        jdbc.update("""
                UPDATE agent_scan_coordination
                SET active_command_id = NULL, started_at_utc = NULL, finished_at_utc = ?
                WHERE site_id = ?
                """, Timestamp.from(now), siteId);
    }

    private State lock(UUID siteId) {
        return jdbc.queryForObject("""
                SELECT active_command_id, started_at_utc, finished_at_utc
                FROM agent_scan_coordination WHERE site_id = ? FOR UPDATE
                """, (rs, row) -> new State(rs.getObject("active_command_id", UUID.class),
                instant(rs.getTimestamp("started_at_utc")), instant(rs.getTimestamp("finished_at_utc"))), siteId);
    }

    private Instant databaseTime() {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class)).toInstant();
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private record State(UUID activeCommandId, Instant startedAt, Instant finishedAt) {
    }
}
