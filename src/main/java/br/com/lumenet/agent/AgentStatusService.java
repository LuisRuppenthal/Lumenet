package br.com.lumenet.agent;

import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import br.com.lumenet.agent.windows.WindowsAgentStatus;
import br.com.lumenet.agent.windows.WindowsNetworkInterfaces;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AgentStatusService {
    private static final Duration CHALLENGE_LIFETIME = Duration.ofSeconds(30);
    private static final Duration STATUS_LIFETIME = Duration.ofSeconds(120);
    private static final Duration CLOCK_TOLERANCE = Duration.ofSeconds(30);

    private final AgentBindingService bindings;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    @Autowired
    public AgentStatusService(AgentBindingService bindings, JdbcTemplate jdbc, ObjectMapper mapper) {
        this(bindings, jdbc, mapper, Clock.systemUTC());
    }

    AgentStatusService(AgentBindingService bindings, JdbcTemplate jdbc, ObjectMapper mapper, Clock clock) {
        this.bindings = bindings;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional
    public Challenge issueChallenge(UUID agentId, UUID siteId, String credential) {
        AgentAuthorization.Binding binding = bindings.lockAuthenticated(agentId, siteId, credential);
        Instant now = now();
        AgentAuthorization.requireValidBinding(binding, binding.credentialHash(), siteId, now);
        Challenge challenge = new Challenge(UUID.randomUUID(), agentId, siteId, now,
                now.plus(CHALLENGE_LIFETIME));
        jdbc.update("""
                INSERT INTO agent_status_challenge
                    (agent_id, site_id, challenge_id, credential_hash, issued_at_utc, expires_at_utc)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (agent_id) DO UPDATE SET site_id = EXCLUDED.site_id,
                    challenge_id = EXCLUDED.challenge_id, credential_hash = EXCLUDED.credential_hash,
                    issued_at_utc = EXCLUDED.issued_at_utc, expires_at_utc = EXCLUDED.expires_at_utc
                """, agentId, siteId, challenge.id(), binding.credentialHash(),
                Timestamp.from(challenge.issuedAt()), Timestamp.from(challenge.expiresAt()));
        return challenge;
    }

    @Transactional
    public void acceptInventory(UUID agentId, UUID siteId, String credential, UUID challengeId,
                                WindowsAgentStatus.Report report) {
        AgentAuthorization.Binding binding = bindings.lockAuthenticated(agentId, siteId, credential);
        if (challengeId == null || report == null) {
            throw invalid();
        }
        List<StoredChallenge> challenges = jdbc.query("""
                SELECT challenge_id, site_id, credential_hash, issued_at_utc, expires_at_utc
                FROM agent_status_challenge WHERE agent_id = ? FOR UPDATE
                """, (rs, row) -> new StoredChallenge(rs.getObject("challenge_id", UUID.class),
                rs.getObject("site_id", UUID.class), rs.getBytes("credential_hash"),
                rs.getTimestamp("issued_at_utc").toInstant(), rs.getTimestamp("expires_at_utc").toInstant()),
                agentId);
        Instant received = now();
        AgentAuthorization.requireValidBinding(binding, binding.credentialHash(), siteId, received);
        if (challenges.isEmpty()) {
            throw invalid();
        }
        StoredChallenge challenge = challenges.getFirst();
        if (!challenge.id().equals(challengeId) || !challenge.siteId().equals(siteId)
                || !MessageDigest.isEqual(binding.credentialHash(), challenge.credentialHash())
                || received.isBefore(challenge.issuedAt()) || !received.isBefore(challenge.expiresAt())) {
            throw invalid();
        }
        validateReport(report, challenge.issuedAt(), received);
        String inventory;
        try {
            inventory = mapper.writeValueAsString(report);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Não foi possível registrar o inventário do agente", exception);
        }
        if (inventory.length() > 65536) {
            throw new AgentValidationException();
        }
        jdbc.update("""
                INSERT INTO agent_status_snapshot
                    (agent_id, site_id, credential_hash, received_at_utc, valid_until_utc, inventory)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb))
                ON CONFLICT (agent_id) DO UPDATE SET site_id = EXCLUDED.site_id,
                    credential_hash = EXCLUDED.credential_hash, received_at_utc = EXCLUDED.received_at_utc,
                    valid_until_utc = EXCLUDED.valid_until_utc, inventory = EXCLUDED.inventory
                """, agentId, siteId, binding.credentialHash(), Timestamp.from(received),
                Timestamp.from(challenge.issuedAt().plus(STATUS_LIFETIME)), inventory);
        jdbc.update("DELETE FROM agent_status_challenge WHERE agent_id = ? AND challenge_id = ?",
                agentId, challengeId);
        Instant completed = now();
        AgentAuthorization.requireValidBinding(binding, binding.credentialHash(), siteId, completed);
        if (completed.isBefore(received) || !completed.isBefore(challenge.expiresAt())) {
            throw invalid();
        }
    }

    @Transactional(readOnly = true)
    public Status status(UUID agentId, UUID siteId) {
        if (agentId == null || !AgentBindingService.DEFAULT_SITE.equals(siteId)) {
            throw invalid();
        }
        List<StoredStatus> rows = jdbc.query("""
                SELECT b.expires_at_utc, b.revoked_at_utc, b.credential_hash,
                       s.credential_hash AS snapshot_hash, s.received_at_utc, s.valid_until_utc, s.inventory
                FROM agent_binding b LEFT JOIN agent_status_snapshot s
                    ON s.agent_id = b.id AND s.site_id = b.site_id
                WHERE b.id = ? AND b.site_id = ?
                """, (rs, row) -> new StoredStatus(rs.getTimestamp("expires_at_utc").toInstant(),
                instant(rs.getTimestamp("revoked_at_utc")), rs.getBytes("credential_hash"),
                rs.getBytes("snapshot_hash"), instant(rs.getTimestamp("received_at_utc")),
                instant(rs.getTimestamp("valid_until_utc")), rs.getString("inventory")), agentId, siteId);
        if (rows.isEmpty()) {
            throw invalid();
        }
        StoredStatus stored = rows.getFirst();
        Instant now = now();
        Availability reason;
        if (stored.revokedAt() != null) {
            reason = Availability.REVOKED;
        } else if (!now.isBefore(stored.credentialExpiresAt())) {
            reason = Availability.CREDENTIAL_EXPIRED;
        } else if (stored.receivedAt() == null) {
            reason = Availability.NEVER_REPORTED;
        } else if (now.isBefore(stored.receivedAt())) {
            reason = Availability.SERVER_CLOCK_INVALID;
        } else if (!MessageDigest.isEqual(stored.credentialHash(), stored.snapshotHash())) {
            reason = Availability.CREDENTIAL_CHANGED;
        } else if (!now.isBefore(stored.validUntil())) {
            reason = Availability.COMMUNICATION_EXPIRED;
        } else {
            reason = Availability.AVAILABLE;
        }
        boolean available = reason == Availability.AVAILABLE;
        WindowsAgentStatus.Report report = null;
        if (available) {
            try {
                report = mapper.readValue(stored.inventory(), WindowsAgentStatus.Report.class);
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException("Inventário persistido do agente inválido", exception);
            }
        }
        return new Status(agentId, siteId, stored.receivedAt(), available, reason, report);
    }

    static void validateReport(WindowsAgentStatus.Report report, Instant issuedAt, Instant receivedAt) {
        if (report.capturedAt().isBefore(issuedAt.minus(CLOCK_TOLERANCE))
                || report.capturedAt().isAfter(receivedAt.plus(CLOCK_TOLERANCE))
                || report.interfaces().size() > 128) {
            throw new AgentValidationException();
        }
        for (WindowsNetworkInterfaces.LocalInterface network : report.interfaces()) {
            if (network.name() == null || network.name().isBlank() || network.name().length() > 256
                    || network.displayName() != null && network.displayName().length() > 256
                    || network.ipv4Addresses().size() > 64) {
                throw new AgentValidationException();
            }
            for (WindowsNetworkInterfaces.Ipv4Address address : network.ipv4Addresses()) {
                if (!validIpv4(address.address()) || address.prefixLength() < 0 || address.prefixLength() > 32) {
                    throw new AgentValidationException();
                }
            }
        }
        boolean candidate = report.interfaces().stream().anyMatch(WindowsNetworkInterfaces.LocalInterface::ipv4Candidate);
        if (candidate != (report.networkState() == WindowsAgentStatus.NetworkState.IPV4_CANDIDATE_PRESENT)) {
            throw new AgentValidationException();
        }
    }

    private static boolean validIpv4(String value) {
        if (value == null || !value.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
            return false;
        }
        for (String part : value.split("\\.")) {
            if ((part.length() > 1 && part.startsWith("0")) || Integer.parseInt(part) > 255) {
                return false;
            }
        }
        return true;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static AgentSecurityException invalid() {
        return new AgentSecurityException("Estado do agente inválido, expirado ou não autorizado");
    }

    public record Challenge(UUID id, UUID agentId, UUID siteId, Instant issuedAt, Instant expiresAt) {}
    public enum Availability {
        AVAILABLE, NEVER_REPORTED, REVOKED, CREDENTIAL_EXPIRED, CREDENTIAL_CHANGED,
        COMMUNICATION_EXPIRED, SERVER_CLOCK_INVALID
    }

    public record Status(UUID agentId, UUID siteId, Instant lastCommunication, boolean available, Availability reason,
                         WindowsAgentStatus.Report currentInventory) {}
    private record StoredChallenge(UUID id, UUID siteId, byte[] credentialHash, Instant issuedAt, Instant expiresAt) {}
    private record StoredStatus(Instant credentialExpiresAt, Instant revokedAt, byte[] credentialHash,
                                byte[] snapshotHash, Instant receivedAt, Instant validUntil, String inventory) {}
}
