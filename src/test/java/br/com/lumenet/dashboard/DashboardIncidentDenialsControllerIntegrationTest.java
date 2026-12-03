package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.List;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.auth.JwtTestSupport;
import br.com.lumenet.auth.JwtTokenService;
import br.com.lumenet.device.CheckType;
import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceRepository;
import br.com.lumenet.device.DeviceType;
import br.com.lumenet.incident.Incident;
import br.com.lumenet.incident.IncidentRepository;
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
class DashboardIncidentDenialsControllerIntegrationTest {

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
    private IncidentRepository incidentRepository;

    @Autowired
    private LogEventRepository logEventRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM log_event");
        jdbcTemplate.update("DELETE FROM incident");
        jdbcTemplate.update("DELETE FROM device");
        mockMvc = JwtTestSupport.withRoleToken(
                webApplicationContext,
                jwtTokenService,
                AppUserRole.READER
        );
    }

    @Test
    void countsOnlyDenyAndDropInsideInclusiveWindowsForIncidentsOpenedInPeriod()
            throws Exception {
        Instant from = Instant.parse("2026-01-01T12:00:00Z");
        Instant to = Instant.parse("2026-01-01T15:00:00Z");
        Device firstDevice = createDevice("First router");
        Device secondDevice = createDevice("Second router");
        Device outsidePeriodDevice = createDevice("Outside router");
        Incident firstIncident = closedIncident(firstDevice, from, from.plusSeconds(600));
        Incident secondIncident = closedIncident(secondDevice, to, to.plusSeconds(60));
        Incident outsidePeriodIncident = closedIncident(
                outsidePeriodDevice,
                from.minusSeconds(1),
                from.plusSeconds(60)
        );
        incidentRepository.saveAllAndFlush(List.of(
                firstIncident,
                secondIncident,
                outsidePeriodIncident
        ));

        Instant firstWindowStart = from.minusSeconds(300);
        Instant firstWindowEnd = from.plusSeconds(600 + 300);
        logEventRepository.saveAllAndFlush(List.of(
                log(LogAction.DENY, firstWindowStart),
                log(LogAction.DROP, from),
                log(LogAction.DENY, firstWindowEnd),
                log(LogAction.ALLOW, from.plusSeconds(1)),
                log(LogAction.DENY, firstWindowStart.minusSeconds(1)),
                log(LogAction.DROP, firstWindowEnd.plusSeconds(1)),
                log(LogAction.DROP, to.minusSeconds(300)),
                log(LogAction.DENY, to.plusSeconds(60 + 300)),
                log(LogAction.ALLOW, to)
        ));

        JwtTestSupport.withoutToken(webApplicationContext)
                .perform(get("/api/dashboard/incident-denials")
                        .param("from", from.toString())
                        .param("to", to.toString()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/dashboard/incident-denials")
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.nextPage").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].incidentId")
                        .value(secondIncident.getId().toString()))
                .andExpect(jsonPath("$.items[0].denialCount").value(2));

        mockMvc.perform(get("/api/dashboard/incident-denials")
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.nextPage").doesNotExist())
                .andExpect(jsonPath("$.items[0].incidentId")
                        .value(firstIncident.getId().toString()))
                .andExpect(jsonPath("$.items[0].denialCount").value(3));
    }

    private Device createDevice(String name) {
        return deviceRepository.saveAndFlush(new Device(
                name,
                "192.0.2.10",
                DeviceType.ROUTER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        ));
    }

    private Incident closedIncident(Device device, Instant openedAt, Instant closedAt) {
        Incident incident = new Incident(device, openedAt);
        incident.close(closedAt);
        return incident;
    }

    private LogEvent log(LogAction action, Instant eventTime) {
        return new LogEvent(
                eventTime,
                "router-test",
                action,
                "192.0.2.1",
                "198.51.100.1",
                443,
                LogProtocol.TCP,
                "{}"
        );
    }
}
