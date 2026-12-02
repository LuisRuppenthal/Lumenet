package br.com.lumenet.check;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import br.com.lumenet.auth.JwtTestSupport;
import br.com.lumenet.auth.JwtTokenService;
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
class CheckHistoryControllerIntegrationTest {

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

    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private CheckResultRepository checkResultRepository;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM incident");
        jdbcTemplate.update("DELETE FROM check_result");
        jdbcTemplate.update("DELETE FROM device");
        mockMvc = JwtTestSupport.withAdminToken(webApplicationContext, jwtTokenService);
    }

    @Test
    void returnsHistoryFilteredByInclusivePeriodInDescendingOrderWithPagination()
            throws Exception {
        Device device = createDevice("History device");
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        checkResultRepository.saveAllAndFlush(Objects.requireNonNull(List.of(
                new CheckResult(device, base, true, 10, null),
                new CheckResult(device, base.plusSeconds(60), false, 20, "timeout"),
                new CheckResult(device, base.plusSeconds(120), true, 30, null),
                new CheckResult(device, base.plusSeconds(180), true, 40, null)
        )));

        mockMvc.perform(get("/api/devices/{deviceId}/checks", device.getId())
                        .param("from", base.plusSeconds(60).toString())
                        .param("to", base.plusSeconds(120).toString())
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].checkedAtUtc")
                        .value(base.plusSeconds(120).toString()))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.nextPage").value(1));

        mockMvc.perform(get("/api/devices/{deviceId}/checks", device.getId())
                        .param("from", base.plusSeconds(60).toString())
                        .param("to", base.plusSeconds(120).toString())
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].checkedAtUtc")
                        .value(base.plusSeconds(60).toString()))
                .andExpect(jsonPath("$.nextPage").doesNotExist());
    }

    @Test
    void usesDefaultPageSizeAndRejectsOversizedPage() throws Exception {
        Device device = createDevice("Default size device");
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        List<CheckResult> results = new ArrayList<>();
        for (int index = 0; index < 101; index++) {
            results.add(new CheckResult(
                    device,
                    base.plusSeconds(index),
                    true,
                    index,
                    null
            ));
        }
        checkResultRepository.saveAllAndFlush(results);

        mockMvc.perform(get("/api/devices/{deviceId}/checks", device.getId())
                        .param("from", base.toString())
                        .param("to", base.plusSeconds(100).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(100))
                .andExpect(jsonPath("$.total").value(101))
                .andExpect(jsonPath("$.nextPage").value(1));

        mockMvc.perform(get("/api/devices/{deviceId}/checks", device.getId())
                        .param("from", base.toString())
                        .param("to", base.plusSeconds(100).toString())
                        .param("size", "1001"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returnsNotFoundForUnknownDevice() throws Exception {
        mockMvc.perform(get("/api/devices/{deviceId}/checks", UUID.randomUUID())
                        .param("from", "2026-01-01T00:00:00Z")
                        .param("to", "2026-01-02T00:00:00Z"))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsProblemDetailForInvalidPeriodParameters() throws Exception {
        UUID deviceId = createDevice("Invalid period device").getId();

        mockMvc.perform(get("/api/devices/{deviceId}/checks", deviceId)
                        .param("from", "2026-01-02T00:00:00Z")
                        .param("to", "2026-01-01T00:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Dados inválidos"));

        mockMvc.perform(get("/api/devices/{deviceId}/checks", deviceId)
                        .param("from", "not-an-instant")
                        .param("to", "2026-01-02T00:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Dados inválidos"));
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
}
