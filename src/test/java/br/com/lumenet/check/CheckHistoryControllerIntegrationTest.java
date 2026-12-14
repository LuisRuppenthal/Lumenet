package br.com.lumenet.check;

import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import br.com.lumenet.auth.JwtTestSupport;
import br.com.lumenet.auth.JwtTokenService;
import br.com.lumenet.auth.AppUserRole;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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

    @Autowired
    private CheckRecordingService checkRecordingService;

    @Autowired
    private PlatformTransactionManager transactionManager;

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

    @Test
    void v2ExposesLegacyAndIndeterminateSeparatelyAndRequiresAuthentication()
            throws Exception {
        Device device = createDevice("Identity history");
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        checkResultRepository.saveAndFlush(new CheckResult(device, base, true, 10, null));
        IdentityAssessment noEvidence = IdentityAssessment.assess(
                List.of(), null, null, base, null
        );
        checkResultRepository.saveAndFlush(CheckResult.fromCheck(
                device, base.plusSeconds(1), TcpCheckOutcome.successful(20), noEvidence
        ));

        String oldPath = "/api/devices/{deviceId}/checks";
        String v2Path = "/api/v2/devices/{deviceId}/checks";
        mockMvc.perform(get(oldPath, device.getId())
                        .param("from", base.toString())
                        .param("to", base.plusSeconds(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].success").value(nullValue()))
                .andExpect(jsonPath("$.items[1].success").value(nullValue()));

        JwtTestSupport.withRoleToken(webApplicationContext, jwtTokenService, AppUserRole.READER)
                .perform(get(v2Path, device.getId())
                        .param("from", base.toString())
                        .param("to", base.plusSeconds(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].connectivity").value("SUCCESS"))
                .andExpect(jsonPath("$.items[0].identity").value("UNKNOWN"))
                .andExpect(jsonPath("$.items[0].result").value("INDETERMINATE"))
                .andExpect(jsonPath("$.items[0].reason").value("NO_REGISTERED_MAC"))
                .andExpect(jsonPath("$.items[0].legacySuccess").value(nullValue()))
                .andExpect(jsonPath("$.items[1].connectivity").value("UNKNOWN"))
                .andExpect(jsonPath("$.items[1].identity").value("UNKNOWN"))
                .andExpect(jsonPath("$.items[1].result").value("INDETERMINATE"))
                .andExpect(jsonPath("$.items[1].reason").value("LEGACY"))
                .andExpect(jsonPath("$.items[1].legacySuccess").value(true));

        JwtTestSupport.withoutToken(webApplicationContext)
                .perform(get(v2Path, device.getId())
                        .param("from", base.toString())
                        .param("to", base.plusSeconds(1).toString()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void persistingAnIndeterminateCheckAndResettingFailuresAreAtomic() {
        Device device = createDevice("Atomic identity");
        jdbcTemplate.update(
                "UPDATE device SET consecutive_failures = 2 WHERE id = ?", device.getId()
        );
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            checkRecordingService.record(device, now, TcpCheckOutcome.successful(5), now);
            throw new IllegalStateException("rollback");
        }));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM check_result WHERE device_id = ?",
                Integer.class, device.getId()));
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT consecutive_failures FROM device WHERE id = ?",
                Integer.class, device.getId()));

        checkRecordingService.record(device, now, TcpCheckOutcome.successful(5), now);
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM check_result WHERE device_id = ?",
                Integer.class, device.getId()));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT consecutive_failures FROM device WHERE id = ?",
                Integer.class, device.getId()));
    }

    @Test
    void v2ReportsConfirmedAndUnconfirmedEvidenceSeparately() throws Exception {
        Device device = deviceRepository.saveAndFlush(Device.withMacAddresses(
                "Evidence history", "192.0.2.10", List.of("AA:BB:CC:DD:EE:01"),
                DeviceType.SERVER, CheckType.TCP, 443, null, null, 10, 1000
        ));
        Instant base = Instant.parse("2026-01-01T00:00:30Z");
        UUID checkId = UUID.randomUUID();
        UUID failureId = UUID.randomUUID();
        UUID mismatchId = UUID.randomUUID();
        UUID expiredId = UUID.randomUUID();
        IdentityAssessment confirmed = IdentityAssessment.assess(
                device.getMacAddresses(), checkId, device.getHost(), base,
                new IdentityEvidence(checkId, device.getHost(), "AA:BB:CC:DD:EE:01",
                        "ethernet", "synthetic", base, Duration.ZERO)
        );
        IdentityAssessment mismatch = IdentityAssessment.assess(
                device.getMacAddresses(), mismatchId, device.getHost(), base,
                new IdentityEvidence(mismatchId, device.getHost(), "AA:BB:CC:DD:EE:02",
                        "ethernet", "synthetic", base, Duration.ZERO)
        );
        IdentityAssessment confirmedFailure = IdentityAssessment.assess(
                device.getMacAddresses(), failureId, device.getHost(), base,
                new IdentityEvidence(failureId, device.getHost(), "AA:BB:CC:DD:EE:01",
                        "ethernet", "synthetic", base, Duration.ZERO)
        );
        IdentityAssessment expired = IdentityAssessment.assess(
                device.getMacAddresses(), expiredId, device.getHost(), base,
                new IdentityEvidence(expiredId, device.getHost(), "AA:BB:CC:DD:EE:01",
                        "ethernet", "synthetic", base.minusSeconds(31), Duration.ofSeconds(31))
        );
        checkResultRepository.saveAllAndFlush(List.of(
                CheckResult.fromCheck(device, base, TcpCheckOutcome.successful(5), confirmed),
                CheckResult.fromCheck(device, base.plusSeconds(1),
                        TcpCheckOutcome.failed(6, "Falha"), confirmedFailure),
                CheckResult.fromCheck(device, base.plusSeconds(2),
                        TcpCheckOutcome.successful(7), mismatch),
                CheckResult.fromCheck(device, base.plusSeconds(3),
                        TcpCheckOutcome.successful(8), expired)
        ));

        mockMvc.perform(get("/api/v2/devices/{deviceId}/checks", device.getId())
                        .param("from", base.toString())
                        .param("to", base.plusSeconds(3).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].result").value("INDETERMINATE"))
                .andExpect(jsonPath("$.items[0].reason").value("EVIDENCE_EXPIRED"))
                .andExpect(jsonPath("$.items[0].evidence.valid").value(false))
                .andExpect(jsonPath("$.items[0].evidence.ageMsAtEvaluation").value(31000))
                .andExpect(jsonPath("$.items[1].connectivity").value("SUCCESS"))
                .andExpect(jsonPath("$.items[1].identity").value("MISMATCH"))
                .andExpect(jsonPath("$.items[1].reason").value("MAC_MISMATCH"))
                .andExpect(jsonPath("$.items[1].result").value("INDETERMINATE"))
                .andExpect(jsonPath("$.items[1].evidence.address").value(device.getHost()))
                .andExpect(jsonPath("$.items[2].result").value("CONFIRMED_FAILURE"))
                .andExpect(jsonPath("$.items[3].result").value("CONFIRMED_SUCCESS"));
    }

    @Test
    void v2ReturnsStatusCalculatedWithCurrentDeviceThresholds() throws Exception {
        Device device = deviceRepository.saveAndFlush(Device.withMacAddresses(
                "Latency status", "192.0.2.10", List.of("AA:BB:CC:DD:EE:01"),
                DeviceType.SERVER, CheckType.TCP, 443, null, null, 10, 1000));
        device.setLatencyThresholds(new br.com.lumenet.device.LatencyThresholds(5, 10, 15, 20));
        deviceRepository.saveAndFlush(device);
        Instant checkedAt = Instant.now().minusSeconds(1);
        UUID checkId = UUID.randomUUID();
        IdentityAssessment confirmed = IdentityAssessment.assess(
                device.getMacAddresses(), checkId, device.getHost(), checkedAt,
                new IdentityEvidence(checkId, device.getHost(), "AA:BB:CC:DD:EE:01",
                        "ethernet", "synthetic", checkedAt, Duration.ZERO));
        checkResultRepository.saveAndFlush(CheckResult.fromCheck(
                device, checkedAt, TcpCheckOutcome.successful(10), confirmed));

        mockMvc.perform(get("/api/v2/devices/{deviceId}/checks", device.getId())
                        .param("from", checkedAt.minusSeconds(1).toString())
                        .param("to", Instant.now().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].latencyStatus").value("YELLOW"))
                .andExpect(jsonPath("$.items[0].latencyStatusDescription").isNotEmpty());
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
