package br.com.lumenet.incident;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import br.com.lumenet.log.LogAction;
import br.com.lumenet.log.LogEvent;
import br.com.lumenet.log.LogEventRepository;
import br.com.lumenet.log.LogProtocol;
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
class IncidentControllerIntegrationTest {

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
    private IncidentRepository incidentRepository;

    @Autowired
    private LogEventRepository logEventRepository;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM log_event");
        jdbcTemplate.update("DELETE FROM incident");
        jdbcTemplate.update("DELETE FROM check_result");
        jdbcTemplate.update("DELETE FROM device");
        mockMvc = JwtTestSupport.withAdminToken(webApplicationContext, jwtTokenService);
    }

    @Test
    void filtersByStatusAndOrdersByNewestOpening() throws Exception {
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        List<Device> devices = createDevices(101, 0);
        List<Incident> openIncidents = new ArrayList<>();
        for (int index = 0; index < devices.size(); index++) {
            openIncidents.add(new Incident(
                    devices.get(index),
                    base.plusSeconds(index)
            ));
        }
        incidentRepository.saveAllAndFlush(openIncidents);

        Device closedDevice = createDevices(1, 101).getFirst();
        Incident closedIncident = new Incident(closedDevice, base.plusSeconds(200));
        closedIncident.close(base.plusSeconds(300));
        incidentRepository.saveAndFlush(closedIncident);

        mockMvc.perform(get("/api/incidents")
                        .param("status", "OPEN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(100))
                .andExpect(jsonPath("$.items[0].openedAtUtc")
                        .value(base.plusSeconds(100).toString()))
                .andExpect(jsonPath("$.total").value(101))
                .andExpect(jsonPath("$.nextPage").value(1));

        mockMvc.perform(get("/api/incidents")
                        .param("status", "CLOSED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].status").value("CLOSED"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.nextPage").doesNotExist());
    }

    @Test
    void rejectsInvalidStatusAndOversizedPage() throws Exception {
        mockMvc.perform(get("/api/incidents").param("status", "INVALID"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/incidents"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Dados inválidos"));

        mockMvc.perform(get("/api/incidents")
                        .param("status", "OPEN")
                        .param("size", "1001"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returnsClosedIncidentLogsWithinExpandedWindowWithPagination() throws Exception {
        Instant openedAt = Instant.parse("2026-01-01T12:00:00Z");
        Device device = createDevices(1, 200).getFirst();
        Incident incident = new Incident(device, openedAt);
        incident.close(openedAt.plusSeconds(5 * 60));
        incidentRepository.saveAndFlush(incident);
        logEventRepository.saveAllAndFlush(Objects.requireNonNull(List.of(
                log(openedAt.minusSeconds(10 * 60)),
                log(openedAt.plusSeconds(15 * 60)),
                log(openedAt.minusSeconds(10 * 60 + 1)),
                log(openedAt.plusSeconds(15 * 60 + 1))
        )));

        mockMvc.perform(get("/api/incidents/{id}/logs", incident.getId())
                        .param("window", "10")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].eventTimeUtc")
                        .value(openedAt.plusSeconds(15 * 60).toString()))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.nextPage").value(1));

        mockMvc.perform(get("/api/incidents/{id}/logs", incident.getId())
                        .param("window", "10")
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].eventTimeUtc")
                        .value(openedAt.minusSeconds(10 * 60).toString()))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.nextPage").doesNotExist());
    }

    @Test
    void includesLogsThroughNowForOpenIncidents() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Device device = createDevices(1, 300).getFirst();
        Incident incident = incidentRepository.saveAndFlush(
                new Incident(device, now.minusSeconds(60))
        );
        logEventRepository.saveAndFlush(Objects.requireNonNull(log(now)));

        mockMvc.perform(get("/api/incidents/{id}/logs", incident.getId())
                        .param("window", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].eventTimeUtc").value(now.toString()))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.nextPage").doesNotExist());
    }

    @Test
    void returnsEmptyPageAndRejectsWindowAboveSixtyMinutes() throws Exception {
        Instant openedAt = Instant.parse("2026-01-01T12:00:00Z");
        Device device = createDevices(1, 400).getFirst();
        Incident incident = new Incident(device, openedAt);
        incident.close(openedAt.plusSeconds(60));
        incidentRepository.saveAndFlush(incident);

        mockMvc.perform(get("/api/incidents/{id}/logs", incident.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.nextPage").doesNotExist());

        mockMvc.perform(get("/api/incidents/{id}/logs", incident.getId())
                        .param("window", "61"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Dados inválidos"));
    }

    @Test
    void returnsNotFoundForUnknownIncident() throws Exception {
        mockMvc.perform(get("/api/incidents/{id}/logs", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Incidente não encontrado"));
    }

    private List<Device> createDevices(int count, int firstIndex) {
        List<Device> devices = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            devices.add(new Device(
                    "Incident device " + (firstIndex + index),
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
        return deviceRepository.saveAllAndFlush(devices);
    }

    private LogEvent log(Instant eventTime) {
        return new LogEvent(
                eventTime,
                "router-a",
                LogAction.DENY,
                "192.0.2.1",
                "198.51.100.1",
                443,
                LogProtocol.TCP,
                "{}"
        );
    }
}
