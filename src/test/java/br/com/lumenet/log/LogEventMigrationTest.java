package br.com.lumenet.log;

import java.sql.Timestamp;
import java.time.Instant;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class LogEventMigrationTest {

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
    void migrationCreatesLogEventTableAndEnforcesItsConstraints() {
        Integer tableCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'log_event'",
                Integer.class
        );
        assertEquals(1, tableCount);

        Integer indexCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_indexes WHERE indexname = 'idx_log_event_event_time'",
                Integer.class
        );
        assertEquals(1, indexCount);

        String insertSql = """
                INSERT INTO log_event (
                    id, received_at_utc, event_time_utc, source_host, action,
                    src_ip, dst_ip, dst_port, protocol, raw_line
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        Instant eventTime = Instant.parse("2026-01-01T12:00:00Z");
        jdbcTemplate.update(insertSql,
                UUID.randomUUID(), Timestamp.from(eventTime), Timestamp.from(eventTime),
                "router-1", "DENY",
                "192.0.2.1", "198.51.100.1", 443, "TCP", "{}");

        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(insertSql,
                        UUID.randomUUID(), Timestamp.from(eventTime), Timestamp.from(eventTime),
                        "router-1", "INVALID",
                        "192.0.2.1", "198.51.100.1", 443, "TCP", "{}"));
    }
}
