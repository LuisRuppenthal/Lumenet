package br.com.lumenet.device;

import java.util.Objects;
import java.util.UUID;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.auth.JwtTestSupport;
import br.com.lumenet.auth.JwtTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class DeviceControllerIntegrationTest {

    @NonNull
    private static final MediaType JSON_MEDIA_TYPE =
            Objects.requireNonNull(MediaType.APPLICATION_JSON);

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

    @BeforeEach
    void cleanDevices() {
        jdbcTemplate.update("DELETE FROM device");
        mockMvc = JwtTestSupport.withAdminToken(webApplicationContext, jwtTokenService);
    }

    @Test
    void createsDeviceAndReturnsCreated() throws Exception {
        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(validDeviceJson("Core router")))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.name").value("Core router"))
                .andExpect(jsonPath("$.enabled").value(true));
    }

    @Test
    void persistsThresholdsAndRejectsInvalidOrUnauthorizedChanges() throws Exception {
        String base = validDeviceJson("Core router");
        mockMvc.perform(post("/api/devices").contentType(JSON_MEDIA_TYPE).content(base))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.latencyThresholds.darkGreen").value(20));
        UUID id = deviceRepository.findAll().getFirst().getId();
        String custom = base.replace("\"timeoutMs\": 1000",
                "\"timeoutMs\": 1000, \"latencyThresholds\": "
                        + "{\"darkGreen\": 10, \"green\": 30, \"yellow\": 60, \"orange\": 120}");
        mockMvc.perform(put("/api/devices/{id}", id).contentType(JSON_MEDIA_TYPE).content(custom))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latencyThresholds.green").value(30));
        mockMvc.perform(put("/api/devices/{id}", id).contentType(JSON_MEDIA_TYPE)
                        .content(custom.replace("\"green\": 30", "\"green\": 10")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.latencyThresholds").exists());
        mockMvc.perform(put("/api/devices/{id}", id).contentType(JSON_MEDIA_TYPE)
                        .content(custom.replace("\"green\": 30", "\"green\": 30.5")))
                .andExpect(status().isBadRequest());
        JwtTestSupport.withoutToken(webApplicationContext)
                .perform(put("/api/devices/{id}", id).contentType(JSON_MEDIA_TYPE).content(base))
                .andExpect(status().isUnauthorized());
        JwtTestSupport.withRoleToken(webApplicationContext, jwtTokenService, AppUserRole.READER)
                .perform(put("/api/devices/{id}", id).contentType(JSON_MEDIA_TYPE).content(base))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/devices/{id}", id).contentType(JSON_MEDIA_TYPE).content(base))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latencyThresholds.green").value(30));
        org.junit.jupiter.api.Assertions.assertEquals(30, jdbcTemplate.queryForObject(
                "SELECT latency_green_ms FROM device WHERE id = ?", Integer.class, id));
    }

    @Test
    void createsDeviceWithMultipleInterfaceMacAddresses() throws Exception {
        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("""
                                {
                                  "name": "Workstation",
                                  "host": "192.0.2.10",
                                  "macAddresses": [
                                    "aa-bb-cc-dd-ee-01",
                                    "11:22:33:44:55:66"
                                  ],
                                  "type": "COMPUTER",
                                  "checkType": "TCP",
                                  "port": 443,
                                  "httpPath": null,
                                  "expectedStatus": null,
                                  "intervalSeconds": 10,
                                  "timeoutMs": 1000
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.macAddress").value("AA:BB:CC:DD:EE:01"))
                .andExpect(jsonPath("$.macAddresses.length()").value(2))
                .andExpect(jsonPath("$.macAddresses[1]").value("11:22:33:44:55:66"));

        Device saved = deviceRepository.findAll().getFirst();
        org.junit.jupiter.api.Assertions.assertEquals(
                java.util.List.of("AA:BB:CC:DD:EE:01", "11:22:33:44:55:66"),
                saved.getMacAddresses()
        );
    }

    @Test
    void acceptsTheLegacySingleMacAddressField() throws Exception {
        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("""
                                {
                                  "name": "Legacy client",
                                  "host": "192.0.2.10",
                                  "macAddress": "AA:BB:CC:DD:EE:01",
                                  "type": "COMPUTER",
                                  "checkType": "TCP",
                                  "port": 443,
                                  "httpPath": null,
                                  "expectedStatus": null,
                                  "intervalSeconds": 10,
                                  "timeoutMs": 1000
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.macAddress").value("AA:BB:CC:DD:EE:01"))
                .andExpect(jsonPath("$.macAddresses[0]").value("AA:BB:CC:DD:EE:01"));
    }

    @Test
    void updatesInterfaceMacAliasesWithoutChangingTheLegacyFieldContract() throws Exception {
        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("""
                                {
                                  "name": "Workstation",
                                  "host": "192.0.2.10",
                                  "macAddresses": ["AA:BB:CC:DD:EE:01"],
                                  "type": "COMPUTER",
                                  "checkType": "TCP",
                                  "port": 443,
                                  "httpPath": null,
                                  "expectedStatus": null,
                                  "intervalSeconds": 10,
                                  "timeoutMs": 1000
                                }
                                """))
                .andExpect(status().isCreated());
        UUID id = deviceRepository.findAll().getFirst().getId();

        mockMvc.perform(put("/api/devices/{id}", id)
                        .contentType(JSON_MEDIA_TYPE)
                        .content("""
                                {
                                  "name": "Workstation",
                                  "host": "192.0.2.10",
                                  "macAddresses": [
                                    "AA:BB:CC:DD:EE:01",
                                    "11:22:33:44:55:66"
                                  ],
                                  "type": "COMPUTER",
                                  "checkType": "TCP",
                                  "port": 443,
                                  "httpPath": null,
                                  "expectedStatus": null,
                                  "intervalSeconds": 10,
                                  "timeoutMs": 1000
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.macAddress").value("AA:BB:CC:DD:EE:01"))
                .andExpect(jsonPath("$.macAddresses.length()").value(2));

        org.junit.jupiter.api.Assertions.assertEquals(
                java.util.List.of("AA:BB:CC:DD:EE:01", "11:22:33:44:55:66"),
                deviceRepository.findById(id).orElseThrow().getMacAddresses()
        );
    }

    @Test
    void createsTvWithIcmpAndNoPort() throws Exception {
        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("""
                                {
                                  "name": "Living room TV",
                                  "host": "192.0.2.10",
                                  "type": "TV",
                                  "checkType": "ICMP",
                                  "port": null,
                                  "httpPath": null,
                                  "expectedStatus": null,
                                  "intervalSeconds": 60,
                                  "timeoutMs": 3000
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("TV"))
                .andExpect(jsonPath("$.checkType").value("ICMP"))
                .andExpect(jsonPath("$.port").value(org.hamcrest.Matchers.nullValue()));

        Device saved = deviceRepository.findAll().getFirst();
        org.junit.jupiter.api.Assertions.assertEquals(DeviceType.TV, saved.getType());
        org.junit.jupiter.api.Assertions.assertNull(saved.getPort());
    }

    @Test
    void rejectsDuplicateNameWithConflict() throws Exception {
        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(validDeviceJson("Core router")))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(validDeviceJson("Core router")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conflito"));
    }

    @Test
    void requiresAuthenticationAndAdministratorRoleForDeviceChanges() throws Exception {
        JwtTestSupport.withoutToken(webApplicationContext)
                .perform(get("/api/devices"))
                .andExpect(status().isUnauthorized());
        JwtTestSupport.withoutToken(webApplicationContext)
                .perform(post("/api/devices/discovery")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"192.0.2.0/30\"}"))
                .andExpect(status().isUnauthorized());

        JwtTestSupport.withRoleToken(webApplicationContext, jwtTokenService, AppUserRole.READER)
                .perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(validDeviceJson("Reader device")))
                .andExpect(status().isForbidden());
        JwtTestSupport.withRoleToken(webApplicationContext, jwtTokenService, AppUserRole.READER)
                .perform(post("/api/devices/discovery")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"192.0.2.0/30\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void discoversCandidatesOnlyAfterAnAdministratorRequest() throws Exception {
        mockMvc.perform(get("/api/devices/discovery/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true));

        mockMvc.perform(post("/api/devices/discovery")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"192.0.2.0/30\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates").isArray());

        org.junit.jupiter.api.Assertions.assertEquals(0, deviceRepository.count());
    }

    @Test
    void rejectsDiscoveryNetworksExceedingTheFixedAddressLimit() throws Exception {
        mockMvc.perform(post("/api/devices/discovery")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"192.0.2.0/23\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "A rede excede o limite de 256 endereços por descoberta"
                ));
    }

    @Test
    void getsUpdatesAndDeactivatesDevice() throws Exception {
        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(validDeviceJson("Core router")))
                .andExpect(status().isCreated());
        UUID id = deviceRepository.findAll().getFirst().getId();

        mockMvc.perform(get("/api/devices/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Core router"));

        mockMvc.perform(put("/api/devices/{id}", id)
                        .contentType(JSON_MEDIA_TYPE)
                        .content(validDeviceJson("Updated router")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated router"));

        mockMvc.perform(delete("/api/devices/{id}", id))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/devices/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(get("/api/devices")
                        .param("page", "0")
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void allowsCreatingDeviceWithNameOfPreviouslyDeactivatedDevice() throws Exception {
        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(validDeviceJson("Redmi-Note-11")))
                .andExpect(status().isCreated());
        UUID deactivatedId = deviceRepository.findAll().getFirst().getId();

        mockMvc.perform(delete("/api/devices/{id}", deactivatedId))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(validDeviceJson("Redmi-Note-11")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Redmi-Note-11"))
                .andExpect(jsonPath("$.enabled").value(true));

        org.junit.jupiter.api.Assertions.assertEquals(2, deviceRepository.count());
        org.junit.jupiter.api.Assertions.assertEquals(
                1,
                deviceRepository.findAllByEnabledTrue(
                        org.springframework.data.domain.PageRequest.of(0, 10)
                ).getTotalElements()
        );
    }

    @Test
    void returnsNotFoundForUnknownDevice() throws Exception {
        mockMvc.perform(get("/api/devices/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Não encontrado"));

        mockMvc.perform(put("/api/devices/{id}", UUID.randomUUID())
                        .contentType(JSON_MEDIA_TYPE)
                        .content(validDeviceJson("Unknown")))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/devices/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void listsDevicesWithPaginationOrderedByName() throws Exception {
        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(validDeviceJson("Zulu router")))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/devices")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(validDeviceJson("Alpha router")))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/devices")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Alpha router"))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.nextPage").value(1));

        mockMvc.perform(get("/api/devices")
                        .param("size", "1001"))
                .andExpect(status().isBadRequest());
    }

    private static @NonNull String validDeviceJson(String name) {
        return Objects.requireNonNull("""
                {
                  "name": "%s",
                  "host": "192.0.2.10",
                  "type": "ROUTER",
                  "checkType": "TCP",
                  "port": 443,
                  "httpPath": null,
                  "expectedStatus": null,
                  "intervalSeconds": 10,
                  "timeoutMs": 1000
                }
                """.formatted(name));
    }
}
