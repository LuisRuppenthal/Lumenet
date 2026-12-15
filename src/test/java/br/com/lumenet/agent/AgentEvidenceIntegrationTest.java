package br.com.lumenet.agent;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.device.TargetPolicyService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "lumenet.check.poll-milliseconds=3600000",
        "lumenet.targets.allowed-cidrs="
})
@Testcontainers(disabledWithoutDocker = true)
class AgentEvidenceIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired AgentBindingService service;
    @Autowired TargetPolicyService policy;
    @Autowired JdbcTemplate jdbc;

    @Test
    void consumptionAndDatabaseOperationRollbackTogetherAndRejectReplay() {
        policy.addCidr("198.51.100.0/24", "admin");
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var command = service.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "198.51.100.12", "198.51.100.0/24");
        var received = response(command);
        assertThrows(IllegalStateException.class, () -> service.acceptEvidence(binding.secret(), received, checked -> {
            jdbc.update("UPDATE agent_binding SET expires_at_utc = CURRENT_TIMESTAMP WHERE id = ?",
                    binding.agentId());
            throw new IllegalStateException("falha sintética");
        }));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM agent_command WHERE id = ? AND consumed_at_utc IS NOT NULL",
                Integer.class, command.commandId()));
        service.acceptEvidence(binding.secret(), received, checked -> {
            assertNotNull(checked.receivedAt());
            assertFalse(checked.validatedAt().isBefore(checked.receivedAt()));
            jdbc.update("UPDATE agent_binding SET expires_at_utc = expires_at_utc WHERE id = ?", binding.agentId());
        });
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_command
                WHERE id = ? AND received_at_utc >= issued_at_utc AND received_at_utc <= consumed_at_utc
                """, Integer.class, command.commandId()));
        assertThrows(AgentSecurityException.class, () -> service.acceptEvidence(binding.secret(), received, x -> {}));
    }

    @Test
    void rejectsExpiredRenewedRevokedAndPolicyRemovedCommands() {
        var cidr = policy.addCidr("203.0.113.0/24", "admin");
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var command = service.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "203.0.113.2", cidr.cidr());
        assertThrows(AgentSecurityException.class, () -> service.acceptEvidence("forjada", response(command), x -> {}));
        var renewed = service.renew(binding.agentId(), AppUserRole.ADMIN, "admin");
        assertThrows(AgentSecurityException.class, () -> service.acceptEvidence(renewed.secret(), response(command), x -> {}));
        var next = service.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "203.0.113.2", cidr.cidr());
        policy.removeCidr(cidr.id(), "admin");
        assertThrows(AgentSecurityException.class, () -> service.acceptEvidence(renewed.secret(), response(next), x -> {}));
        service.revoke(binding.agentId(), AppUserRole.ADMIN, "admin");
        assertThrows(AgentSecurityException.class, () -> service.acceptEvidence(renewed.secret(), response(next), x -> {}));
    }

    @Test
    void expiredAndLegacyCommandsNeverReachOperation() {
        policy.addCidr("198.18.0.0/24", "admin");
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var command = service.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "198.18.0.1", "198.18.0.0/24");
        jdbc.update("UPDATE agent_command SET expires_at_utc = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE id = ?",
                command.commandId());
        assertThrows(AgentSecurityException.class,
                () -> service.acceptEvidence(binding.secret(), response(command), x -> {
                    throw new AssertionError("operação não deve executar");
                }));
        UUID legacy = service.issueCommand(binding.agentId(), binding.siteId(), "198.18.0.0/24");
        var uncorrelated = new AgentEvidenceEnvelope.Received(legacy, UUID.randomUUID(), binding.agentId(),
                binding.siteId(), "198.18.0.1", "Ethernet", command.expiresAt());
        assertThrows(AgentSecurityException.class,
                () -> service.acceptEvidence(binding.secret(), uncorrelated, x -> {
                    throw new AssertionError("operação não deve executar");
                }));
    }

    @Test
    void callbackCannotInvalidatePolicyBindingOrCommandBeforeCommit() {
        var cidr = policy.addCidr("198.19.0.0/24", "admin");
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var command = service.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "198.19.0.5", cidr.cidr());
        var received = response(command);

        assertThrows(AgentSecurityException.class, () -> service.acceptEvidence(binding.secret(), received,
                checked -> policy.removeCidr(cidr.id(), "admin")));
        assertThrows(AgentSecurityException.class, () -> service.acceptEvidence(binding.secret(), received,
                checked -> service.revoke(binding.agentId(), AppUserRole.ADMIN, "admin")));
        assertThrows(AgentSecurityException.class, () -> service.acceptEvidence(binding.secret(), received,
                checked -> jdbc.update("UPDATE agent_command SET check_id = ? WHERE id = ?",
                        UUID.randomUUID(), command.commandId())));

        service.acceptEvidence(binding.secret(), received, checked -> {});
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM allowed_target_cidr WHERE id = ?",
                Integer.class, cidr.id()));
    }

    @Test
    void policyRemovalWaitsForEvidenceTransaction() throws Exception {
        var cidr = policy.addCidr("192.0.2.0/24", "admin");
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var command = service.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "192.0.2.20", cidr.cidr());
        CountDownLatch insideOperation = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch removing = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var accepting = executor.submit(() -> service.acceptEvidence(binding.secret(), response(command), checked -> {
                insideOperation.countDown();
                try {
                    if (!release.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timeout sintético");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(exception);
                }
            }));
            assertTrue(insideOperation.await(10, TimeUnit.SECONDS));
            var removingPolicy = executor.submit(() -> {
                removing.countDown();
                policy.removeCidr(cidr.id(), "admin");
            });
            try {
                assertTrue(removing.await(10, TimeUnit.SECONDS));
                assertThrows(java.util.concurrent.TimeoutException.class,
                        () -> removingPolicy.get(300, TimeUnit.MILLISECONDS));
            } finally {
                release.countDown();
            }
            accepting.get(10, TimeUnit.SECONDS);
            removingPolicy.get(10, TimeUnit.SECONDS);
        }
    }

    private static AgentEvidenceEnvelope.Received response(AgentEvidenceEnvelope.Issued command) {
        return new AgentEvidenceEnvelope.Received(command.commandId(), command.checkId(), command.agentId(),
                command.siteId(), command.address(), "Ethernet", command.expiresAt());
    }
}
