package br.com.lumenet.incident;

import java.util.Objects;
import java.util.UUID;

import br.com.lumenet.LumenetApplication;
import br.com.lumenet.device.CheckType;
import br.com.lumenet.check.CheckOutcome;
import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceRepository;
import br.com.lumenet.device.DeviceType;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers(disabledWithoutDocker = true)
class IncidentRestartIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void preservesOpenIncidentAndFailureCountAfterContextRestart() {
        UUID deviceId;

        try (ConfigurableApplicationContext context = startApplicationContext()) {
            DeviceRepository deviceRepository = context.getBean(DeviceRepository.class);
            IncidentRepository incidentRepository = context.getBean(IncidentRepository.class);
            IncidentService incidentService = context.getBean(IncidentService.class);

            Device device = deviceRepository.saveAndFlush(new Device(
                    "Restart test device",
                    "192.0.2.20",
                    DeviceType.SERVER,
                    CheckType.TCP,
                    443,
                    null,
                    null,
                    10,
                    1000
            ));
            deviceId = Objects.requireNonNull(device.getId());

            incidentService.processCheckOutcome(deviceId, CheckOutcome.CONFIRMED_FAILURE);
            incidentService.processCheckOutcome(deviceId, CheckOutcome.CONFIRMED_FAILURE);
            incidentService.processCheckOutcome(deviceId, CheckOutcome.CONFIRMED_FAILURE);

            assertEquals(3, deviceRepository.findById(deviceId)
                    .orElseThrow().getConsecutiveFailures());
            assertTrue(incidentRepository
                    .findFirstByDevice_IdAndStatusOrderByOpenedAtUtcDesc(
                            deviceId, IncidentStatus.OPEN
                    )
                    .isPresent());
        }

        try (ConfigurableApplicationContext context = startApplicationContext()) {
            DeviceRepository deviceRepository = context.getBean(DeviceRepository.class);
            IncidentRepository incidentRepository = context.getBean(IncidentRepository.class);
            Device restoredDevice = deviceRepository.findById(deviceId).orElseThrow();
            Incident restoredIncident = incidentRepository
                    .findFirstByDevice_IdAndStatusOrderByOpenedAtUtcDesc(
                            deviceId, IncidentStatus.OPEN
                    )
                    .orElseThrow();

            assertEquals(3, restoredDevice.getConsecutiveFailures());
            assertEquals(IncidentStatus.OPEN, restoredIncident.getStatus());

            context.getBean(IncidentService.class)
                    .processCheckOutcome(deviceId, CheckOutcome.CONFIRMED_FAILURE);

            assertEquals(4, deviceRepository.findById(deviceId)
                    .orElseThrow().getConsecutiveFailures());
            assertEquals(IncidentStatus.OPEN, incidentRepository
                    .findFirstByDevice_IdAndStatusOrderByOpenedAtUtcDesc(
                            deviceId, IncidentStatus.OPEN
                    )
                    .orElseThrow().getStatus());
            assertEquals(1, incidentRepository.count());
        }
    }

    private ConfigurableApplicationContext startApplicationContext() {
        return new SpringApplicationBuilder(LumenetApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.datasource.url=" + postgres.getJdbcUrl(),
                        "--spring.datasource.username=" + postgres.getUsername(),
                        "--spring.datasource.password=" + postgres.getPassword(),
                        "--lumenet.check.poll-milliseconds=3600000",
                        "--spring.main.lazy-initialization=true",
                        "--spring.main.banner-mode=off"
                );
    }
}
