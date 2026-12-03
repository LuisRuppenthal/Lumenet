package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.ArrayList;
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
class DashboardUnstableControllerIntegrationTest {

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

    private MockMvc mockMvc;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM incident");
        jdbcTemplate.update("DELETE FROM device");
        mockMvc = JwtTestSupport.withRoleToken(
                webApplicationContext,
                jwtTokenService,
                AppUserRole.READER
        );
    }

    @Test
    void ranksIncidentsOpenedInPeriodByCountThenNameAndReturnsAtMostFive()
            throws Exception {
        Instant from = Instant.parse("2026-01-01T00:00:00Z");
        Instant to = Instant.parse("2026-01-31T23:59:59Z");
        Device alpha = createDevice("Alpha");
        Device beta = createDevice("Beta");
        Device delta = createDevice("Delta");
        Device charlie = createDevice("Charlie");
        Device echo = createDevice("Echo");
        Device zulu = createDevice("Zulu");
        Device outsidePeriod = createDevice("Outside period");

        List<Incident> incidents = new ArrayList<>();
        incidents.add(closedIncident(alpha, from));
        incidents.add(closedIncident(alpha, from.plusSeconds(60)));
        incidents.add(closedIncident(alpha, to));
        incidents.add(closedIncident(beta, from.plusSeconds(120)));
        incidents.add(closedIncident(beta, to));
        incidents.add(closedIncident(delta, from.plusSeconds(180)));
        incidents.add(closedIncident(delta, to));
        incidents.add(closedIncident(charlie, from.plusSeconds(240)));
        incidents.add(closedIncident(echo, from.plusSeconds(300)));
        incidents.add(closedIncident(zulu, from.plusSeconds(360)));
        incidents.add(closedIncident(outsidePeriod, from.minusSeconds(1)));
        incidentRepository.saveAllAndFlush(incidents);

        JwtTestSupport.withoutToken(webApplicationContext)
                .perform(get("/api/dashboard/unstable")
                        .param("from", from.toString())
                        .param("to", to.toString()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/dashboard/unstable")
                        .param("from", from.toString())
                        .param("to", to.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].deviceName").value("Alpha"))
                .andExpect(jsonPath("$[0].incidentCount").value(3))
                .andExpect(jsonPath("$[1].deviceName").value("Beta"))
                .andExpect(jsonPath("$[1].incidentCount").value(2))
                .andExpect(jsonPath("$[2].deviceName").value("Delta"))
                .andExpect(jsonPath("$[2].incidentCount").value(2))
                .andExpect(jsonPath("$[3].deviceName").value("Charlie"))
                .andExpect(jsonPath("$[3].incidentCount").value(1))
                .andExpect(jsonPath("$[4].deviceName").value("Echo"))
                .andExpect(jsonPath("$[4].incidentCount").value(1));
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

    private Incident closedIncident(Device device, Instant openedAt) {
        Incident incident = new Incident(device, openedAt);
        incident.close(openedAt.plusSeconds(1));
        return incident;
    }
}
