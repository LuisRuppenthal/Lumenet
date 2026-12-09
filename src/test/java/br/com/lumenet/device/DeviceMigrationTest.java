package br.com.lumenet.device;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class DeviceMigrationTest {

    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void migrationCreatesDeviceTableAndEnforcesUniqueNamesAmongEnabledDevices() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'device'",
                Integer.class
        );
        assertTrue(count != null && count == 1);

        String insertSql = """
                INSERT INTO device (
                    id, name, host, type, enabled, check_type, port,
                    interval_seconds, timeout_ms, consecutive_failures, created_at_utc
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                """;

        jdbcTemplate.update(insertSql,
                UUID.randomUUID(), "Router 1", "192.0.2.1", "ROUTER", true,
                "TCP", 443, 10, 1000, 0);

        jdbcTemplate.update(insertSql,
                UUID.randomUUID(), "Router 1", "192.0.2.3", "ROUTER", false,
                "TCP", 443, 10, 1000, 0);

        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(insertSql,
                        UUID.randomUUID(), "Router 1", "192.0.2.2", "ROUTER", true,
                        "TCP", 80, 10, 1000, 0));
    }

    @Test
    void migrationAllowsIcmpWithoutPortAndRejectsTcpWithoutPort() {
        String insertSql = """
                INSERT INTO device (
                    id, name, host, type, enabled, check_type, port,
                    interval_seconds, timeout_ms, consecutive_failures, created_at_utc
                ) VALUES (?, ?, ?, ?, ?, ?, CAST(? AS INTEGER), ?, ?, ?, CURRENT_TIMESTAMP)
                """;

        jdbcTemplate.update(insertSql,
                UUID.randomUUID(), "TV ICMP", "192.0.2.10", "TV", true,
                "ICMP", null, 60, 3000, 0);

        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(insertSql,
                        UUID.randomUUID(), "TCP without port", "192.0.2.11", "COMPUTER",
                        true, "TCP", null, 60, 3000, 0));
    }
}
