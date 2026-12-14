package br.com.lumenet.check;

import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers(disabledWithoutDocker = true)
class CheckIdentityMigrationTest {

    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void preservesBothLegacyOutcomesWithoutConfirmingIdentity() {
        String schema = "check_identity_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(schema)
                .defaultSchema(schema)
                .target(MigrationVersion.fromVersion("10"))
                .load()
                .migrate();

        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setUrl(postgres.getJdbcUrl() + "&currentSchema=" + schema);
        dataSource.setUsername(postgres.getUsername());
        dataSource.setPassword(postgres.getPassword());
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID deviceId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO device (
                    id, name, host, type, enabled, check_type, port,
                    interval_seconds, timeout_ms, consecutive_failures, created_at_utc
                ) VALUES (?, 'Legacy', '192.0.2.10', 'SERVER', true, 'TCP', 443,
                          10, 1000, 2, CURRENT_TIMESTAMP)
                """, deviceId);
        UUID incidentId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO incident (id, device_id, opened_at_utc, status)
                VALUES (?, ?, CURRENT_TIMESTAMP, 'OPEN')
                """, incidentId, deviceId);
        UUID successId = UUID.randomUUID();
        UUID failureId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO check_result (id, device_id, checked_at_utc, success, latency_ms)
                VALUES (?, ?, CURRENT_TIMESTAMP, ?, 15)
                """, successId, deviceId, true);
        jdbc.update("""
                INSERT INTO check_result (id, device_id, checked_at_utc, success, latency_ms)
                VALUES (?, ?, CURRENT_TIMESTAMP, ?, 25)
                """, failureId, deviceId, false);

        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(schema)
                .defaultSchema(schema)
                .load()
                .migrate();

        for (UUID id : new UUID[]{successId, failureId}) {
            assertEquals("UNKNOWN", jdbc.queryForObject(
                    "SELECT connectivity FROM check_result WHERE id = ?", String.class, id));
            assertEquals("UNKNOWN", jdbc.queryForObject(
                    "SELECT identity_status FROM check_result WHERE id = ?", String.class, id));
            assertEquals("INDETERMINATE", jdbc.queryForObject(
                    "SELECT outcome FROM check_result WHERE id = ?", String.class, id));
            assertEquals("LEGACY", jdbc.queryForObject(
                    "SELECT outcome_reason FROM check_result WHERE id = ?", String.class, id));
        }
        assertEquals(Boolean.TRUE, jdbc.queryForObject(
                "SELECT success FROM check_result WHERE id = ?", Boolean.class, successId));
        assertEquals(Boolean.FALSE, jdbc.queryForObject(
                "SELECT success FROM check_result WHERE id = ?", Boolean.class, failureId));
        assertEquals(15L, jdbc.queryForObject(
                "SELECT latency_ms FROM check_result WHERE id = ?", Long.class, successId));
        assertEquals(25L, jdbc.queryForObject(
                "SELECT latency_ms FROM check_result WHERE id = ?", Long.class, failureId));
        assertEquals(0, jdbc.queryForObject(
                "SELECT consecutive_failures FROM device WHERE id = ?", Integer.class, deviceId));
        assertEquals("OPEN", jdbc.queryForObject(
                "SELECT status FROM incident WHERE id = ?", String.class, incidentId));
        assertEquals(20, jdbc.queryForObject(
                "SELECT latency_dark_green_ms FROM device WHERE id = ?", Integer.class, deviceId));
        assertEquals(200, jdbc.queryForObject(
                "SELECT latency_orange_ms FROM device WHERE id = ?", Integer.class, deviceId));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "UPDATE device SET latency_green_ms = 20 WHERE id = ?", deviceId));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                UPDATE check_result SET outcome = 'CONFIRMED_SUCCESS',
                    connectivity = 'SUCCESS'
                WHERE id = ?
                """, successId));
    }
}
