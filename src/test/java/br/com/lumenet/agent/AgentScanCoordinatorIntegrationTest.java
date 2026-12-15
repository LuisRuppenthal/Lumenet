package br.com.lumenet.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "lumenet.check.poll-milliseconds=3600000",
        "lumenet.targets.allowed-cidrs="
})
@Testcontainers(disabledWithoutDocker = true)
class AgentScanCoordinatorIntegrationTest {
    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired AgentScanCoordinator coordinator;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void concurrentReservationsAllowOnlyOnePerSite() throws Exception {
        UUID site = UUID.randomUUID();
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> reserveOnce(site, start));
            var second = executor.submit(() -> reserveOnce(site, start));
            start.countDown();
            assertNotEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        }
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM agent_scan_coordination WHERE site_id = ? AND active_command_id IS NOT NULL",
                Integer.class, site));
        coordinator.reserve(UUID.randomUUID(), UUID.randomUUID());
    }

    @Test
    void requiresActualCompletionAndEnforcesIntervalAfterCompletion() {
        UUID site = UUID.randomUUID();
        UUID command = UUID.randomUUID();
        coordinator.reserve(site, command);
        assertThrows(AgentSecurityException.class, () -> coordinator.finish(site, UUID.randomUUID()));
        assertThrows(AgentSecurityException.class, () -> coordinator.finish(UUID.randomUUID(), command));
        assertThrows(AgentSecurityException.class, () -> coordinator.reserve(site, UUID.randomUUID()));

        coordinator.finish(site, command);
        assertThrows(AgentSecurityException.class, () -> coordinator.finish(site, command));
        assertThrows(AgentSecurityException.class, () -> coordinator.reserve(site, UUID.randomUUID()));
        jdbc.update("""
                UPDATE agent_scan_coordination SET finished_at_utc = clock_timestamp() - INTERVAL '55 seconds'
                WHERE site_id = ?
                """, site);
        assertThrows(AgentSecurityException.class, () -> coordinator.reserve(site, UUID.randomUUID()));
        jdbc.update("""
                UPDATE agent_scan_coordination SET finished_at_utc = clock_timestamp() - INTERVAL '60 seconds'
                WHERE site_id = ?
                """, site);
        coordinator.reserve(site, UUID.randomUUID());
    }

    @Test
    void reservationSurvivesRollbackOfTheCallingTransaction() {
        UUID site = UUID.randomUUID();
        UUID command = UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            coordinator.reserve(site, command);
            status.setRollbackOnly();
        });
        assertThrows(AgentSecurityException.class, () -> coordinator.reserve(site, UUID.randomUUID()));
        coordinator.finish(site, command);
    }

    @Test
    void doesNotReleaseOnElapsedTimeOrBackwardDatabaseTime() {
        UUID site = UUID.randomUUID();
        UUID command = UUID.randomUUID();
        coordinator.reserve(site, command);
        jdbc.update("""
                UPDATE agent_scan_coordination SET started_at_utc = clock_timestamp() - INTERVAL '1 hour'
                WHERE site_id = ?
                """, site);
        assertThrows(AgentSecurityException.class, () -> coordinator.reserve(site, UUID.randomUUID()));
        jdbc.update("""
                UPDATE agent_scan_coordination SET started_at_utc = clock_timestamp() + INTERVAL '1 hour'
                WHERE site_id = ?
                """, site);
        assertThrows(AgentSecurityException.class, () -> coordinator.finish(site, command));
        assertTrue(jdbc.queryForObject("""
                SELECT active_command_id IS NOT NULL FROM agent_scan_coordination WHERE site_id = ?
                """, Boolean.class, site));
    }

    private boolean reserveOnce(UUID site, CountDownLatch start) throws InterruptedException {
        start.await();
        try {
            coordinator.reserve(site, UUID.randomUUID());
            return true;
        } catch (AgentSecurityException exception) {
            return false;
        }
    }
}
