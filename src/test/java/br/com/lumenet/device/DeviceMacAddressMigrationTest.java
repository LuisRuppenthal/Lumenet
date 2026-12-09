package br.com.lumenet.device;

import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Testcontainers(disabledWithoutDocker = true)
class DeviceMacAddressMigrationTest {

    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void migratesTheLegacyMacColumnIntoAnOrderedAlias() {
        String schema = "mac_alias_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(schema)
                .defaultSchema(schema)
                .target(MigrationVersion.fromVersion("9"))
                .load()
                .migrate();

        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setUrl(postgres.getJdbcUrl() + "&currentSchema=" + schema);
        dataSource.setUsername(postgres.getUsername());
        dataSource.setPassword(postgres.getPassword());
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        UUID deviceId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO device (
                    id, name, host, mac_address, type, enabled, check_type, port,
                    interval_seconds, timeout_ms, consecutive_failures, created_at_utc
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                """,
                deviceId,
                "Legacy device",
                "192.0.2.10",
                "aa-bb-cc-dd-ee-01",
                "COMPUTER",
                true,
                "TCP",
                443,
                10,
                1000,
                0
        );

        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(schema)
                .defaultSchema(schema)
                .load()
                .migrate();

        assertEquals(
                "AA:BB:CC:DD:EE:01",
                jdbcTemplate.queryForObject(
                        "SELECT mac_address FROM device_mac_address "
                                + "WHERE device_id = ? AND position = 0",
                        String.class,
                        deviceId
                )
        );
    }
}
