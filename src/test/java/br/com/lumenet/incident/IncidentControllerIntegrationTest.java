package br.com.lumenet.incident;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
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
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private IncidentRepository incidentRepository;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM incident");
        jdbcTemplate.update("DELETE FROM check_result");
        jdbcTemplate.update("DELETE FROM device");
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
}
