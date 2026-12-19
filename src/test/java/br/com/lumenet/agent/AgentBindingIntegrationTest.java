package br.com.lumenet.agent;

import java.util.UUID;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.agent.windows.WindowsAgentStatus;
import br.com.lumenet.agent.windows.WindowsNetworkInterfaces;
import br.com.lumenet.device.TargetPolicyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
    private AgentStatusService statusService;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private TargetPolicyService policy;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void agentEndpointsAreDisabledByDefault() {
        assertTrue(applicationContext.getBeansOfType(AgentAdminController.class).isEmpty());
        assertTrue(applicationContext.getBeansOfType(AgentChannelController.class).isEmpty());
        assertTrue(applicationContext.getBeansOfType(AgentCommandController.class).isEmpty());
        assertTrue(applicationContext.getBeansOfType(AgentAdminScanController.class).isEmpty());
        assertTrue(applicationContext.getBeansOfType(AgentScanCommandController.class).isEmpty());
    }

    @Test
    void authenticatedInventoryIsSingleUseAndExpiresWithoutPresentingOldInterfaces() {
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        UUID id = binding.agentId();
        UUID site = binding.siteId();
        assertFalse(statusService.status(id, site).available());
        assertThrows(AgentSecurityException.class,
                () -> statusService.issueChallenge(id, site, "A".repeat(43)));
        assertThrows(AgentSecurityException.class,
                () -> statusService.issueChallenge(id, UUID.randomUUID(), binding.secret()));
        var challenge = statusService.issueChallenge(id, site, binding.secret());
        var report = inventory(Instant.now());
        assertThrows(AgentSecurityException.class, () ->
                statusService.acceptInventory(id, site, binding.secret(), UUID.randomUUID(), report));
        statusService.acceptInventory(id, site, binding.secret(), challenge.id(), report);
        assertTrue(statusService.status(id, site).available());
        assertEquals(report, statusService.status(id, site).currentInventory());
        assertThrows(AgentSecurityException.class, () ->
                statusService.acceptInventory(id, site, binding.secret(), challenge.id(), report));

        jdbc.update("UPDATE agent_status_snapshot SET valid_until_utc = CURRENT_TIMESTAMP WHERE agent_id = ?", id);
        var stale = statusService.status(id, site);
        assertFalse(stale.available());
        assertEquals(AgentStatusService.Availability.COMMUNICATION_EXPIRED, stale.reason());
        assertNull(stale.currentInventory());
        assertTrue(stale.lastCommunication() != null);
    }

    @Test
    void renewalAndRevocationInvalidateChallengeAndPreviousStatus() {
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        UUID id = binding.agentId();
        UUID site = binding.siteId();
        var first = statusService.issueChallenge(id, site, binding.secret());
        statusService.acceptInventory(id, site, binding.secret(), first.id(), inventory(Instant.now()));
        var pending = statusService.issueChallenge(id, site, binding.secret());
        var renewed = service.renew(id, AppUserRole.ADMIN, "admin");
        assertFalse(statusService.status(id, site).available());
        assertThrows(AgentSecurityException.class, () ->
                statusService.acceptInventory(id, site, renewed.secret(), pending.id(), inventory(Instant.now())));
        assertThrows(AgentSecurityException.class,
                () -> statusService.issueChallenge(id, site, binding.secret()));
        var current = statusService.issueChallenge(id, site, renewed.secret());
        statusService.acceptInventory(id, site, renewed.secret(), current.id(), inventory(Instant.now()));
        service.revoke(id, AppUserRole.ADMIN, "admin");
        assertFalse(statusService.status(id, site).available());
        assertThrows(AgentSecurityException.class,
                () -> statusService.issueChallenge(id, site, renewed.secret()));
    }

    @Test
    void expiredChallengeCannotUpdateInventory() {
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var challenge = statusService.issueChallenge(binding.agentId(), binding.siteId(), binding.secret());
        jdbc.update("UPDATE agent_status_challenge SET expires_at_utc = CURRENT_TIMESTAMP WHERE agent_id = ?",
                binding.agentId());
        assertThrows(AgentSecurityException.class, () -> statusService.acceptInventory(
                binding.agentId(), binding.siteId(), binding.secret(), challenge.id(), inventory(Instant.now())));
        assertNull(statusService.status(binding.agentId(), binding.siteId()).lastCommunication());
    }

    @Test
    void statusIsUnavailableAtExactly120SecondsAndOnClockRollback() {
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var challenge = statusService.issueChallenge(binding.agentId(), binding.siteId(), binding.secret());
        statusService.acceptInventory(binding.agentId(), binding.siteId(), binding.secret(),
                challenge.id(), inventory(Instant.now()));
        Instant expiry = challenge.issuedAt().plusSeconds(120);
        var before = statusAt(expiry.minusNanos(1000));
        var boundary = statusAt(expiry);
        var rollback = statusAt(challenge.issuedAt().minusSeconds(1));
        assertTrue(before.status(binding.agentId(), binding.siteId()).available());
        assertFalse(boundary.status(binding.agentId(), binding.siteId()).available());
        assertFalse(rollback.status(binding.agentId(), binding.siteId()).available());
    }

    @Test
    void expiryDuringSaveRollsBackInventoryAndConsumption() {
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var challenge = statusService.issueChallenge(binding.agentId(), binding.siteId(), binding.secret());
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(challenge.issuedAt().plusSeconds(1), challenge.expiresAt());
        var slowService = new AgentStatusService(service, jdbc, mapper, clock);
        var report = inventory(challenge.issuedAt());
        assertThrows(AgentSecurityException.class, () -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(ignored -> slowService.acceptInventory(binding.agentId(),
                        binding.siteId(), binding.secret(), challenge.id(), report)));
        assertNull(statusService.status(binding.agentId(), binding.siteId()).lastCommunication());
        statusService.acceptInventory(binding.agentId(), binding.siteId(), binding.secret(), challenge.id(), report);
        assertTrue(statusService.status(binding.agentId(), binding.siteId()).available());
    }

    private AgentStatusService statusAt(Instant instant) {
        return new AgentStatusService(service, jdbc, mapper, Clock.fixed(instant, ZoneOffset.UTC));
    }

    @Test
    void concurrentInventoryResponsesConsumeChallengeOnce() throws Exception {
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var challenge = statusService.issueChallenge(binding.agentId(), binding.siteId(), binding.secret());
        var report = inventory(Instant.now());
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> first = executor.submit(() -> {
                start.await();
                try {
                    statusService.acceptInventory(binding.agentId(), binding.siteId(), binding.secret(),
                            challenge.id(), report);
                    return true;
                } catch (AgentSecurityException exception) {
                    return false;
                }
            });
            Future<Boolean> second = executor.submit(() -> {
                start.await();
                try {
                    statusService.acceptInventory(binding.agentId(), binding.siteId(), binding.secret(),
                            challenge.id(), report);
                    return true;
                } catch (AgentSecurityException exception) {
                    return false;
                }
            });
            start.countDown();
            assertNotEquals(first.get(), second.get());
        }
    }

    private static WindowsAgentStatus.Report inventory(Instant capturedAt) {
        var network = new WindowsNetworkInterfaces.LocalInterface("ethernet", "Ethernet", 1, true, false,
                List.of(new WindowsNetworkInterfaces.Ipv4Address("192.0.2.1", 24)));
        return new WindowsAgentStatus.Report(capturedAt,
                WindowsAgentStatus.NetworkState.IPV4_CANDIDATE_PRESENT, List.of(network));
    }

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
    void renewalCodeIsBoundToAgentAndCredentialAndMayRecoverAnExpiredCredential() {
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var other = service.pair(AppUserRole.ADMIN, "admin");
        var code = service.createRenewalCode(binding.agentId(), AppUserRole.ADMIN, "admin");
        assertThrows(AgentSecurityException.class, () -> service.redeemRenewalCode(
                other.agentId(), other.siteId(), other.secret(), code.code()));
        assertThrows(AgentSecurityException.class, () -> service.redeemRenewalCode(
                binding.agentId(), binding.siteId(), other.secret(), code.code()));
        jdbc.update("UPDATE agent_binding SET expires_at_utc = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE id = ?",
                binding.agentId());
        var renewed = service.redeemRenewalCode(binding.agentId(), binding.siteId(), binding.secret(), code.code());
        assertNotEquals(binding.secret(), renewed.secret());
        assertThrows(AgentSecurityException.class, () -> service.redeemRenewalCode(
                binding.agentId(), binding.siteId(), renewed.secret(), code.code()));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_binding_audit
                WHERE agent_id = ? AND action = 'RENEW' AND actor = 'admin'
                """, Integer.class, binding.agentId()));
    }

    @Test
    void renewalCodeExpiresAndIsInvalidatedByRevocation() {
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var expired = service.createRenewalCode(binding.agentId(), AppUserRole.ADMIN, "admin");
        jdbc.update("UPDATE agent_renewal_code SET expires_at_utc = CURRENT_TIMESTAMP WHERE agent_id = ?",
                binding.agentId());
        assertThrows(AgentSecurityException.class, () -> service.redeemRenewalCode(
                binding.agentId(), binding.siteId(), binding.secret(), expired.code()));
        var pending = service.createRenewalCode(binding.agentId(), AppUserRole.ADMIN, "admin");
        service.revoke(binding.agentId(), AppUserRole.ADMIN, "admin");
        assertThrows(AgentSecurityException.class, () -> service.redeemRenewalCode(
                binding.agentId(), binding.siteId(), binding.secret(), pending.code()));
    }

    @Test
    void onlyOneConcurrentRenewalCanConsumeTheCode() throws Exception {
        var binding = service.pair(AppUserRole.ADMIN, "admin");
        var previous = service.createRenewalCode(binding.agentId(), AppUserRole.ADMIN, "admin");
        var code = service.createRenewalCode(binding.agentId(), AppUserRole.ADMIN, "admin");
        assertThrows(AgentSecurityException.class, () -> service.redeemRenewalCode(
                binding.agentId(), binding.siteId(), binding.secret(), previous.code()));
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> first = executor.submit(() -> renewOnce(start, binding, code));
            Future<Boolean> second = executor.submit(() -> renewOnce(start, binding, code));
            start.countDown();
            assertNotEquals(first.get(), second.get());
        }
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

    private boolean renewOnce(CountDownLatch start, AgentBindingService.IssuedCredential binding,
                              AgentBindingService.PairingCode code) throws InterruptedException {
        start.await();
        try {
            service.redeemRenewalCode(binding.agentId(), binding.siteId(), binding.secret(), code.code());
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
