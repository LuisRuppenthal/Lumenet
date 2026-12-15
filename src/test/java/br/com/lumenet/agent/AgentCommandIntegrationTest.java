package br.com.lumenet.agent;

import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.device.TargetPolicyService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "lumenet.agent.channel.enabled=true",
        "lumenet.agent.commands.enabled=true",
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
    @Autowired TargetPolicyService policy;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired WebApplicationContext context;
    @Autowired PlatformTransactionManager transactions;
    private MockMvc channel;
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
}
