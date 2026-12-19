package br.com.lumenet.agent;

import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.auth.JwtTestSupport;
import br.com.lumenet.auth.JwtTokenService;
import br.com.lumenet.device.TargetPolicyService;
import br.com.lumenet.device.TargetPolicyException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "lumenet.agent.channel.enabled=true",
        "lumenet.agent.commands.enabled=true",
        "lumenet.agent.scans.enabled=true",
        "lumenet.check.poll-milliseconds=3600000",
        "lumenet.targets.allowed-cidrs="
})
@Testcontainers(disabledWithoutDocker = true)
class AgentCommandIntegrationTest {
    private static final int PROXY_PORT = 8444;
    private static final String NEXT = "/agent-channel/commands/next";
    private static final String FAILURE = "/agent-channel/commands/failure";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired AgentBindingService bindings;
    @Autowired AgentCommandService commands;
    @Autowired AgentScanCommandService scans;
    @Autowired AgentScanCoordinator scanCoordinator;
    @Autowired TargetPolicyService policy;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired WebApplicationContext context;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JwtTokenService jwt;
    private MockMvc channel;
    private MockMvc admin;
    private MockMvc reader;
    private MockMvc anonymous;
    private X509Certificate certificate;

    @BeforeEach
    void setUp() throws Exception {
        byte[] encoded = {1, 2, 3};
        certificate = mock(X509Certificate.class);
        when(certificate.getEncoded()).thenReturn(encoded);
        String pin = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encoded));
        Filter jwt = ((FilterRegistrationBean<?>) context.getBean("jwtAuthorizationFilter")).getFilter();
        channel = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(new AgentProxyBoundary(PROXY_PORT, pin), jwt).build();
        admin = JwtTestSupport.withAdminToken(context, this.jwt);
        reader = JwtTestSupport.withRoleToken(context, this.jwt, AppUserRole.READER);
        anonymous = JwtTestSupport.withoutToken(context);
    }

    @Test
    void authenticatedAdminScanIsDeliveredOnceAndFinishedAfterReporting() throws Exception {
        var cidr = policy.addCidr("198.22.0.0/24", "admin");
        var binding = bindings.pair(AppUserRole.ADMIN, "admin");
        jdbc.update("""
                UPDATE agent_scan_coordination SET finished_at_utc = clock_timestamp() - INTERVAL '61 seconds'
                WHERE site_id = ? AND active_command_id IS NULL
                """, binding.siteId());
        String adminPath = "/api/admin/agents/" + binding.agentId() + "/scans";
        String requestBody = "{\"targetCidr\":\"198.22.0.0/24\"}";
        anonymous.perform(secureAdmin(post(adminPath)).contentType(MediaType.APPLICATION_JSON).content(requestBody))
                .andExpect(status().isUnauthorized());
        reader.perform(secureAdmin(post(adminPath)).contentType(MediaType.APPLICATION_JSON).content(requestBody))
                .andExpect(status().isForbidden());
        admin.perform(post(adminPath).contentType(MediaType.APPLICATION_JSON).content(requestBody))
                .andExpect(status().isForbidden());

        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            scans.issue(binding.agentId(), "198.22.0.0/24", AppUserRole.ADMIN, "admin");
            transaction.setRollbackOnly();
        });
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_scan_coordination
                WHERE site_id = ? AND active_command_id IS NOT NULL
                """, Integer.class, binding.siteId()));

        JsonNode issued = mapper.readTree(admin.perform(secureAdmin(post(adminPath))
                        .contentType(MediaType.APPLICATION_JSON).content(requestBody))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString());
        UUID commandId = UUID.fromString(issued.get("commandId").asText());
        Instant issuedAt = Instant.parse(issued.get("issuedAt").asText());
        Instant expiresAt = Instant.parse(issued.get("expiresAt").asText());
        Clock expiring = mock(Clock.class);
        when(expiring.instant()).thenReturn(issuedAt.plusMillis(1), issuedAt.plusMillis(2), expiresAt);
        var delayed = new AgentScanCommandService(bindings, scanCoordinator, jdbc, expiring);
        assertThrows(AgentSecurityException.class, () -> new TransactionTemplate(transactions).execute(transaction ->
                delayed.claimNext(binding.agentId(), binding.siteId(), binding.secret())));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_scan_command WHERE id = ? AND dispatched_at_utc IS NOT NULL
                """, Integer.class, commandId));
        String statusPath = adminPath + "/" + commandId;
        anonymous.perform(secureAdmin(get(statusPath))).andExpect(status().isUnauthorized());
        reader.perform(secureAdmin(get(statusPath))).andExpect(status().isForbidden());
        admin.perform(secureAdmin(get(statusPath))).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("PENDING"));
        assertThrows(TargetPolicyException.class, () -> policy.removeCidr(cidr.id(), "admin"));
        String identity = mapper.writeValueAsString(new AgentScanCommandController.IdentityRequest(
                binding.agentId(), binding.siteId()));
        String nextPath = "/agent-channel/scans/next";
        channel.perform(proxy(nextPath).contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isUnauthorized());
        JsonNode command = mapper.readTree(channel.perform(proxy(nextPath)
                        .header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("IPV4_SCAN"))
                .andExpect(jsonPath("$.commandId").value(commandId.toString()))
                .andReturn().getResponse().getContentAsString());
        channel.perform(proxy(nextPath).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isNoContent());

        var result = new AgentScanCommandController.ResultRequest(binding.agentId(), binding.siteId(),
                Instant.parse(command.get("expiresAt").asText()), true, 0, null);
        when(expiring.instant()).thenReturn(expiresAt);
        assertThrows(AgentSecurityException.class, () -> new TransactionTemplate(transactions).executeWithoutResult(
                transaction -> delayed.acceptResult(binding.agentId(), binding.siteId(), binding.secret(),
                        commandId, expiresAt, true, 0, null)));
        String resultPath = "/agent-channel/scans/" + commandId + "/result";
        channel.perform(proxy(resultPath).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(result)))
                .andExpect(status().isUnauthorized());
        channel.perform(proxy(resultPath).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(result)))
                .andExpect(status().isNoContent());
        channel.perform(proxy(resultPath).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(result)))
                .andExpect(status().isNoContent());
        var changed = new AgentScanCommandController.ResultRequest(binding.agentId(), binding.siteId(),
                Instant.parse(command.get("expiresAt").asText()), true, 1, null);
        channel.perform(proxy(resultPath).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(changed)))
                .andExpect(status().isUnauthorized());
        String finishPath = "/agent-channel/scans/" + commandId + "/finish";
        channel.perform(proxy(finishPath).contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isUnauthorized());
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            scans.finish(binding.agentId(), binding.siteId(), binding.secret(), commandId);
            transaction.setRollbackOnly();
        });
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_scan_coordination
                WHERE site_id = ? AND active_command_id = ?
                """, Integer.class, binding.siteId(), commandId));
        channel.perform(proxy(finishPath).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isNoContent());

        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_scan_coordination
                WHERE site_id = ? AND active_command_id IS NOT NULL
                """, Integer.class, binding.siteId()));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_scan_command
                WHERE id = ? AND complete = TRUE AND candidate_count = 0 AND finished_at_utc IS NOT NULL
                """, Integer.class, commandId));
        admin.perform(secureAdmin(get(statusPath))).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("FINISHED"))
                .andExpect(jsonPath("$.complete").value(true));

        jdbc.update("""
                UPDATE agent_scan_coordination SET finished_at_utc = clock_timestamp() - INTERVAL '61 seconds'
                WHERE site_id = ?
                """, binding.siteId());
        var expired = scans.issue(binding.agentId(), "198.22.0.0/24", AppUserRole.ADMIN, "admin");
        jdbc.update("""
                UPDATE agent_scan_command SET issued_at_utc = clock_timestamp() - INTERVAL '31 seconds',
                    expires_at_utc = clock_timestamp() - INTERVAL '1 second' WHERE id = ?
                """, expired.commandId());
        assertTrue(scans.claimNext(binding.agentId(), binding.siteId(), binding.secret()).isEmpty());
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_scan_command WHERE id = ? AND complete = FALSE
                    AND candidate_count = 0 AND finished_at_utc IS NOT NULL AND dispatched_at_utc IS NULL
                """, Integer.class, expired.commandId()));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_scan_coordination
                WHERE site_id = ? AND active_command_id IS NOT NULL
                """, Integer.class, binding.siteId()));
        policy.removeCidr(cidr.id(), "admin");
    }

    @Test
    void concurrentCidrRemovalCannotOvertakeAScanReservation() throws Exception {
        var cidr = policy.addCidr("198.23.0.0/24", "admin");
        var binding = bindings.pair(AppUserRole.ADMIN, "admin");
        jdbc.update("""
                UPDATE agent_scan_coordination SET finished_at_utc = clock_timestamp() - INTERVAL '61 seconds'
                WHERE site_id = ? AND active_command_id IS NULL
                """, binding.siteId());
        var reserved = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var issuing = executor.submit(() -> new TransactionTemplate(transactions).execute(transaction -> {
                var issued = scans.issue(binding.agentId(), cidr.cidr(), AppUserRole.ADMIN, "admin");
                reserved.countDown();
                try {
                    if (!commit.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Tempo esgotado no teste sintético");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(exception);
                }
                return issued;
            }));
            assertTrue(reserved.await(10, TimeUnit.SECONDS));
            var removing = executor.submit(() -> policy.removeCidr(cidr.id(), "admin"));
            try {
                assertThrows(TimeoutException.class, () -> removing.get(300, TimeUnit.MILLISECONDS));
            } finally {
                commit.countDown();
            }
            var issued = issuing.get(10, TimeUnit.SECONDS);
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> removing.get(10, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof TargetPolicyException);
            assertTrue(scans.claimNext(binding.agentId(), binding.siteId(), binding.secret()).isPresent());
            scans.acceptResult(binding.agentId(), binding.siteId(), binding.secret(), issued.commandId(),
                    issued.expiresAt(), false, 0, "Busca sintética interrompida");
            var status = scans.status(binding.agentId(), issued.commandId());
            assertEquals("STOPPING", status.state());
            assertEquals(false, status.complete());
            assertEquals("Busca sintética interrompida", status.reason());
            assertThrows(TargetPolicyException.class, () -> policy.removeCidr(cidr.id(), "admin"));
            scans.finish(binding.agentId(), binding.siteId(), binding.secret(), issued.commandId());
        } finally {
            commit.countDown();
        }
        policy.removeCidr(cidr.id(), "admin");
    }

    @Test
    void endpointDeliversOnceAndRecordsOnlyNonExecution() throws Exception {
        policy.addCidr("192.0.2.0/24", "admin");
        var binding = bindings.pair(AppUserRole.ADMIN, "admin");
        var issued = bindings.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "192.0.2.1", "192.0.2.0/24");
        String identity = mapper.writeValueAsString(new AgentCommandController.IdentityRequest(
                binding.agentId(), binding.siteId()));
        channel.perform(post(NEXT).contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isNotFound());
        channel.perform(proxy(NEXT).contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isUnauthorized());
        channel.perform(proxy(NEXT).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.type").value("IDENTITY_EVIDENCE"))
                .andExpect(jsonPath("$.commandId").value(issued.commandId().toString()))
                .andExpect(jsonPath("$.checkId").value(issued.checkId().toString()))
                .andExpect(jsonPath("$.siteId").value(binding.siteId().toString()))
                .andExpect(jsonPath("$.targetCidr").value(issued.targetCidr()))
                .andExpect(jsonPath("$.address").value(issued.address()))
                .andExpect(jsonPath("$.issuedAt").value(issued.issuedAt().toString()))
                .andExpect(jsonPath("$.expiresAt").value(issued.expiresAt().toString()));
        channel.perform(proxy(NEXT).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isNoContent()).andExpect(header().string("Cache-Control", "no-store"));

        var altered = new AgentCommandController.FailureRequest(binding.agentId(), binding.siteId(),
                issued.commandId(), issued.expiresAt().plusSeconds(1), AgentCommandService.FailureOutcome.REJECTED);
        channel.perform(proxy(FAILURE).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(altered)))
                .andExpect(status().isUnauthorized());
        var failure = new AgentCommandController.FailureRequest(binding.agentId(), binding.siteId(),
                issued.commandId(), issued.expiresAt(), AgentCommandService.FailureOutcome.UNAVAILABLE);
        String body = mapper.writeValueAsString(failure);
        channel.perform(proxy(FAILURE).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace("UNAVAILABLE", "SUCCESS")))
                .andExpect(status().isBadRequest());
        channel.perform(proxy(FAILURE).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent()).andExpect(header().string("Cache-Control", "no-store"));
        channel.perform(proxy(FAILURE).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        assertEquals("UNAVAILABLE", jdbc.queryForObject(
                "SELECT outcome FROM agent_command_failure WHERE command_id = ?", String.class, issued.commandId()));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_command WHERE id = ? AND dispatched_at_utc IS NOT NULL
                    AND received_at_utc IS NOT NULL AND consumed_at_utc IS NOT NULL
                """, Integer.class, issued.commandId()));
    }

    @Test
    void rejectsOtherAgentSiteCredentialLegacyAndUnclaimedCommands() {
        policy.addCidr("198.51.100.0/24", "admin");
        var first = bindings.pair(AppUserRole.ADMIN, "admin");
        var other = bindings.pair(AppUserRole.ADMIN, "admin");
        var issued = bindings.issueEvidenceCommand(first.agentId(), first.siteId(), UUID.randomUUID(),
                "198.51.100.1", "198.51.100.0/24");
        UUID legacy = bindings.issueCommand(first.agentId(), first.siteId(), "198.51.100.0/24");
        assertThrows(AgentSecurityException.class, () -> commands.claimNext(first.agentId(), UUID.randomUUID(), first.secret()));
        assertThrows(AgentSecurityException.class, () -> commands.claimNext(first.agentId(), first.siteId(), other.secret()));
        assertThrows(AgentSecurityException.class, () -> commands.acceptFailure(first.agentId(), first.siteId(),
                first.secret(), issued.commandId(), issued.expiresAt(), AgentCommandService.FailureOutcome.REJECTED));
        assertThrows(AgentSecurityException.class, () -> commands.acceptFailure(first.agentId(), first.siteId(),
                first.secret(), legacy, issued.expiresAt(), AgentCommandService.FailureOutcome.REJECTED));
        assertTrue(commands.claimNext(first.agentId(), first.siteId(), first.secret()).isPresent());
        assertThrows(AgentSecurityException.class, () -> commands.acceptFailure(other.agentId(), other.siteId(),
                other.secret(), issued.commandId(), issued.expiresAt(), AgentCommandService.FailureOutcome.REJECTED));
        assertFalse(commands.claimNext(first.agentId(), first.siteId(), first.secret()).isPresent());
    }

    @Test
    void expirationRevocationRenewalAndPolicyChangesPreventDeliveryAndResults() {
        var cidr = policy.addCidr("203.0.113.0/24", "admin");
        var binding = bindings.pair(AppUserRole.ADMIN, "admin");
        var issued = bindings.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "203.0.113.1", cidr.cidr());
        policy.removeCidr(cidr.id(), "admin");
        assertThrows(AgentSecurityException.class, () -> commands.claimNext(binding.agentId(), binding.siteId(), binding.secret()));
        policy.addCidr("203.0.113.0/24", "admin");
        assertTrue(commands.claimNext(binding.agentId(), binding.siteId(), binding.secret()).isPresent());
        var allowed = policy.listCidrs(0, 1000).items().stream().filter(c -> c.cidr().equals("203.0.113.0/24"))
                .findFirst().orElseThrow();
        policy.removeCidr(allowed.id(), "admin");
        assertThrows(AgentSecurityException.class, () -> commands.acceptFailure(binding.agentId(), binding.siteId(),
                binding.secret(), issued.commandId(), issued.expiresAt(), AgentCommandService.FailureOutcome.REJECTED));
        policy.addCidr("203.0.113.0/24", "admin");
        var renewed = bindings.renew(binding.agentId(), AppUserRole.ADMIN, "admin");
        assertThrows(AgentSecurityException.class, () -> commands.acceptFailure(binding.agentId(), binding.siteId(),
                renewed.secret(), issued.commandId(), issued.expiresAt(), AgentCommandService.FailureOutcome.REJECTED));
        var expired = bindings.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "203.0.113.2", "203.0.113.0/24");
        assertTrue(commands.claimNext(binding.agentId(), binding.siteId(), renewed.secret()).isPresent());
        jdbc.update("UPDATE agent_command SET expires_at_utc = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE id = ?",
                expired.commandId());
        assertThrows(AgentSecurityException.class, () -> commands.acceptFailure(binding.agentId(), binding.siteId(),
                renewed.secret(), expired.commandId(), expired.expiresAt(), AgentCommandService.FailureOutcome.REJECTED));
        bindings.revoke(binding.agentId(), AppUserRole.ADMIN, "admin");
        assertThrows(AgentSecurityException.class,
                () -> commands.claimNext(binding.agentId(), binding.siteId(), renewed.secret()));
    }

    @Test
    void concurrentClaimsAndNewServiceInstanceCannotRedeliver() throws Exception {
        policy.addCidr("198.18.0.0/24", "admin");
        var binding = bindings.pair(AppUserRole.ADMIN, "admin");
        bindings.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "198.18.0.1", "198.18.0.0/24");
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var one = executor.submit(() -> {
                start.await();
                return commands.claimNext(binding.agentId(), binding.siteId(), binding.secret());
            });
            var two = executor.submit(() -> {
                start.await();
                return commands.claimNext(binding.agentId(), binding.siteId(), binding.secret());
            });
            start.countDown();
            assertEquals(1, (one.get(10, TimeUnit.SECONDS).isPresent() ? 1 : 0)
                    + (two.get(10, TimeUnit.SECONDS).isPresent() ? 1 : 0));
        }
        var restarted = new AgentCommandService(bindings, jdbc, Clock.systemUTC());
        var result = new TransactionTemplate(transactions).execute(status ->
                restarted.claimNext(binding.agentId(), binding.siteId(), binding.secret()));
        assertTrue(result.isEmpty());
    }

    @Test
    void expiryAndClockRollbackNeverCommitDeliveryOrFailure() {
        policy.addCidr("198.20.0.0/24", "admin");
        var binding = bindings.pair(AppUserRole.ADMIN, "admin");
        var issued = bindings.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "198.20.0.1", "198.20.0.0/24");
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(issued.issuedAt().plusSeconds(3),
                issued.issuedAt().plusSeconds(3), issued.issuedAt().plusSeconds(2));
        var rollingBack = new AgentCommandService(bindings, jdbc, clock);
        assertThrows(AgentSecurityException.class, () -> new TransactionTemplate(transactions).execute(status ->
                rollingBack.claimNext(binding.agentId(), binding.siteId(), binding.secret())));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM agent_command WHERE id = ? AND dispatched_at_utc IS NOT NULL",
                Integer.class, issued.commandId()));

        var expired = new AgentCommandService(bindings, jdbc, Clock.fixed(issued.expiresAt(), java.time.ZoneOffset.UTC));
        assertTrue(new TransactionTemplate(transactions).execute(status ->
                expired.claimNext(binding.agentId(), binding.siteId(), binding.secret())).isEmpty());
        assertTrue(commands.claimNext(binding.agentId(), binding.siteId(), binding.secret()).isPresent());
        assertThrows(AgentSecurityException.class, () -> new TransactionTemplate(transactions).executeWithoutResult(status ->
                expired.acceptFailure(binding.agentId(), binding.siteId(), binding.secret(), issued.commandId(),
                        issued.expiresAt(), AgentCommandService.FailureOutcome.REJECTED)));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM agent_command_failure WHERE command_id = ?",
                Integer.class, issued.commandId()));
    }

    @Test
    void concurrentFailureReportsAreConsumedOnce() throws Exception {
        policy.addCidr("198.21.0.0/24", "admin");
        var binding = bindings.pair(AppUserRole.ADMIN, "admin");
        var issued = bindings.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "198.21.0.1", "198.21.0.0/24");
        assertTrue(commands.claimNext(binding.agentId(), binding.siteId(), binding.secret()).isPresent());
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> report = () -> {
                start.await();
                try {
                    commands.acceptFailure(binding.agentId(), binding.siteId(), binding.secret(), issued.commandId(),
                            issued.expiresAt(), AgentCommandService.FailureOutcome.UNAVAILABLE);
                    return true;
                } catch (AgentSecurityException expected) {
                    return false;
                }
            };
            var one = executor.submit(report);
            var two = executor.submit(report);
            start.countDown();
            assertEquals(1, (one.get(10, TimeUnit.SECONDS) ? 1 : 0) + (two.get(10, TimeUnit.SECONDS) ? 1 : 0));
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM agent_command_failure WHERE command_id = ?",
                Integer.class, issued.commandId()));
    }

    @Test
    void policyRemovalWaitsUntilDispatchTransactionCompletes() throws Exception {
        var cidr = policy.addCidr("198.19.0.0/24", "admin");
        var binding = bindings.pair(AppUserRole.ADMIN, "admin");
        bindings.issueEvidenceCommand(binding.agentId(), binding.siteId(), UUID.randomUUID(),
                "198.19.0.1", cidr.cidr());
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var removing = new CountDownLatch(1);
        var calls = new AtomicInteger();
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 2) {
                locked.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("timeout sintético");
                }
            }
            return Instant.now();
        });
        var blocking = new AgentCommandService(bindings, jdbc, clock);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var claiming = executor.submit(() -> new TransactionTemplate(transactions).execute(status ->
                    blocking.claimNext(binding.agentId(), binding.siteId(), binding.secret())));
            assertTrue(locked.await(10, TimeUnit.SECONDS));
            var removal = executor.submit(() -> {
                removing.countDown();
                policy.removeCidr(cidr.id(), "admin");
            });
            try {
                assertTrue(removing.await(10, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> removal.get(300, TimeUnit.MILLISECONDS));
            } finally {
                release.countDown();
            }
            assertTrue(claiming.get(10, TimeUnit.SECONDS).isPresent());
            removal.get(10, TimeUnit.SECONDS);
        }
    }

    private MockHttpServletRequestBuilder proxy(String path) {
        return post(path).servletPath(path).secure(true).with(request -> {
            request.setLocalPort(PROXY_PORT);
            request.setAttribute("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate});
            return request;
        });
    }

    private static MockHttpServletRequestBuilder secureAdmin(MockHttpServletRequestBuilder request) {
        return request.secure(true).requestAttr("jakarta.servlet.request.cipher_suite", "TLS_TEST");
    }
}
