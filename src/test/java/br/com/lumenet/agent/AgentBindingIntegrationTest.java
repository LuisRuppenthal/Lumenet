package br.com.lumenet.agent;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.device.TargetPolicyService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "lumenet.check.poll-milliseconds=3600000",
        "lumenet.targets.allowed-cidrs="
})
@Testcontainers(disabledWithoutDocker = true)
class AgentBindingIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private AgentBindingService service;

    @Autowired
    private TargetPolicyService policy;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void pairingCodeIsSingleUseAndExpiresWithoutCreatingABinding() {
        var code = service.createPairingCode(AppUserRole.ADMIN, "admin");
        var binding = service.redeemPairingCode(code.code());
        assertEquals(AgentBindingService.DEFAULT_SITE, binding.siteId());
        assertThrows(AgentSecurityException.class, () -> service.redeemPairingCode(code.code()));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM agent_binding_audit WHERE agent_id = ? AND actor = 'admin'",
                Integer.class, binding.agentId()));

        var expired = service.createPairingCode(AppUserRole.ADMIN, "admin");
        jdbc.update("UPDATE agent_pairing_code SET expires_at_utc = CURRENT_TIMESTAMP - INTERVAL '1 second'");
        assertThrows(AgentSecurityException.class, () -> service.redeemPairingCode(expired.code()));
    }

    @Test
    void concurrentPairingConsumesCodeOnlyOnce() throws Exception {
        var code = service.createPairingCode(AppUserRole.ADMIN, "admin");
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> first = executor.submit(() -> redeemOnce(start, code.code()));
            Future<Boolean> second = executor.submit(() -> redeemOnce(start, code.code()));
            start.countDown();
            assertNotEquals(first.get(), second.get());
        }
    }

    @Test
    void persistsRevocationRenewalAuditAndAtomicReplayProtection() throws Exception {
        var cidr = policy.addCidr("192.0.2.0/24", "admin");
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        UUID site = AgentBindingService.DEFAULT_SITE;
        UUID id = binding.agentId();
        assertThrows(AgentSecurityException.class,
                () -> service.issueCommand(id, UUID.randomUUID(), cidr.cidr()));
        UUID command = service.issueCommand(id, site, cidr.cidr());
        assertThrows(AgentSecurityException.class,
                () -> service.acceptResult(UUID.randomUUID(), binding.secret(), site, command));
        assertThrows(AgentSecurityException.class,
                () -> service.acceptResult(id, binding.secret(), UUID.randomUUID(), command));
        assertThrows(AgentSecurityException.class,
                () -> service.acceptResult(id, "credencial-incorreta", site, command));

        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> first = executor.submit(() -> acceptOnce(start, id, binding.secret(), site, command));
            Future<Boolean> second = executor.submit(() -> acceptOnce(start, id, binding.secret(), site, command));
            start.countDown();
            assertNotEquals(first.get(), second.get());
        }
        assertThrows(AgentSecurityException.class,
                () -> service.acceptResult(id, binding.secret(), site, command));

        UUID pending = service.issueCommand(id, site, cidr.cidr());
        var renewed = service.renew(id, AppUserRole.ADMIN, "admin");
        assertNotEquals(binding.secret(), renewed.secret());
        assertThrows(AgentSecurityException.class,
                () -> service.acceptResult(id, binding.secret(), site, pending));
        assertThrows(AgentSecurityException.class,
                () -> service.acceptResult(id, renewed.secret(), site, pending));
        UUID renewedCommand = service.issueCommand(id, site, cidr.cidr());
        policy.removeCidr(cidr.id(), "admin");
        assertThrows(AgentSecurityException.class,
                () -> service.acceptResult(id, renewed.secret(), site, renewedCommand));

        service.revoke(id, AppUserRole.ADMIN, "admin");
        assertThrows(AgentSecurityException.class,
                () -> service.acceptResult(id, renewed.secret(), site, renewedCommand));
        assertThrows(AgentSecurityException.class,
                () -> service.renew(id, AppUserRole.ADMIN, "admin"));
        assertEquals(3, jdbc.queryForObject(
                "SELECT COUNT(*) FROM agent_binding_audit WHERE agent_id = ?", Integer.class, id));
        assertThrows(DataAccessException.class,
                () -> jdbc.update("DELETE FROM agent_binding_audit WHERE agent_id = ?", id));
        byte[] storedHash = jdbc.queryForObject(
                "SELECT credential_hash FROM agent_binding WHERE id = ?", byte[].class, id);
        assertFalse(java.util.Arrays.equals(storedHash,
                renewed.secret().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private boolean redeemOnce(CountDownLatch start, String code) throws InterruptedException {
        start.await();
        try {
            service.redeemPairingCode(code);
            return true;
        } catch (AgentSecurityException exception) {
            return false;
        }
    }

    private boolean acceptOnce(CountDownLatch start, UUID id, String secret, UUID site, UUID command)
            throws InterruptedException {
        start.await();
        try {
            service.acceptResult(id, secret, site, command);
            return true;
        } catch (AgentSecurityException exception) {
            return false;
        }
    }
}
