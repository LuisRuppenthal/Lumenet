package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.List;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.auth.JwtTestSupport;
import br.com.lumenet.auth.JwtTokenService;
import br.com.lumenet.check.CheckResult;
import br.com.lumenet.check.CheckResultRepository;
import br.com.lumenet.device.CheckType;
import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceRepository;
import br.com.lumenet.device.DeviceType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.NonNull;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "lumenet.check.poll-milliseconds=3600000")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class DashboardUptimeControllerIntegrationTest {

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
    @NonNull
    private WebApplicationContext webApplicationContext;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private CheckResultRepository checkResultRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM check_result");
        jdbcTemplate.update("DELETE FROM device");
        mockMvc = JwtTestSupport.withRoleToken(
                webApplicationContext,
                jwtTokenService,
                AppUserRole.READER
        );
    }

    @Test
    void returnsAvailabilityForPeriodIncludingNullAndRequiresAuthentication() throws Exception {
        Instant from = Instant.parse("2026-01-01T00:00:00Z");
        Instant to = Instant.parse("2026-01-02T00:00:00Z");
        Device monitored = createDevice("Monitored");
        Device withoutChecks = createDevice("Without checks");
        checkResultRepository.saveAllAndFlush(List.of(
                result(monitored, from, true),
                result(monitored, from.plusSeconds(60), true),
                result(monitored, from.plusSeconds(120), false),
                result(monitored, to, true),
                result(monitored, to.plusSeconds(1), true)
        ));

        JwtTestSupport.withoutToken(webApplicationContext)
                .perform(get("/api/dashboard/uptime")
                        .param("from", from.toString())
                        .param("to", to.toString()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/dashboard/uptime")
                        .param("from", from.toString())
                        .param("to", to.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].deviceId").value(monitored.getId().toString()))
                .andExpect(jsonPath("$[0].availabilityPercent").value(75.0))
                .andExpect(jsonPath("$[1].deviceId").value(withoutChecks.getId().toString()))
                .andExpect(jsonPath("$[1].availabilityPercent").doesNotExist());
    }

    private Device createDevice(String name) {
        return deviceRepository.saveAndFlush(new Device(
                name,
                "192.0.2.10",
                DeviceType.SERVER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        ));
    }

    private CheckResult result(Device device, Instant checkedAt, boolean success) {
        return new CheckResult(device, checkedAt, success, 1, null);
    }
}
