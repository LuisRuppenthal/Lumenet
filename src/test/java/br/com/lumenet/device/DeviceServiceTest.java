package br.com.lumenet.device;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.lumenet.incident.IncidentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceServiceTest {

    @Mock
    private DeviceRepository deviceRepository;

    @Mock
    private IncidentService incidentService;

    @SuppressWarnings("null")
    @Test
    void createsValidDeviceAndReturnsPersistedDevice() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            DeviceValidator validator = new DeviceValidator(
                    factory.getValidator(),
                    new AllowedTargetPolicy(List.of("192.0.2.0/24"), false)
            );
            DeviceService service = new DeviceService(
                    deviceRepository, validator, incidentService);
            DeviceCreateRequest request = validRequest();
            Device persistedDevice = new Device(
                    request.name(),
                    request.host(),
                    request.type(),
                    request.checkType(),
                    request.port(),
                    request.httpPath(),
                    request.expectedStatus(),
                    request.intervalSeconds(),
                    request.timeoutMs()
            );
            when(deviceRepository.save(any(Device.class))).thenReturn(persistedDevice);

            Device result = service.create(request);

            assertSame(persistedDevice, result);
            verify(deviceRepository).save(any(Device.class));
            verify(deviceRepository).flush();
        }
    }

    @SuppressWarnings("null")
    @Test
    void rejectsDuplicateNameBeforeSaving() {
        when(deviceRepository.existsByNameAndEnabledTrue("Core router")).thenReturn(true);

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            DeviceValidator validator = new DeviceValidator(
                    factory.getValidator(),
                    new AllowedTargetPolicy(List.of("192.0.2.0/24"), false)
            );
            DeviceService service = new DeviceService(
                    deviceRepository, validator, incidentService);
            DeviceCreateRequest request = validRequest();

            assertThrows(DuplicateDeviceNameException.class,
                    () -> service.create(request));
            verify(deviceRepository, never()).save(any(Device.class));
        }
    }

    @SuppressWarnings("null")
    @Test
    void updatesDeviceAndResetsConsecutiveFailuresWhenOperationalSettingsChange() {
        UUID id = Objects.requireNonNull(UUID.randomUUID());
        Device persisted = validDevice();
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            DeviceValidator validator = new DeviceValidator(
                    factory.getValidator(),
                    new AllowedTargetPolicy(List.of("192.0.2.0/24"), false)
            );
            DeviceService service = new DeviceService(
                    deviceRepository, validator, incidentService);
            DeviceCreateRequest update = validRequest();
            update = new DeviceCreateRequest(
                    "Core router 2",
                    "192.0.2.20",
                    "AA:BB:CC:DD:EE:02",
                    update.type(),
                    update.checkType(),
                    8443,
                    update.httpPath(),
                    update.expectedStatus(),
                    update.intervalSeconds(),
                    update.timeoutMs()
            );
            when(deviceRepository.findById(id)).thenReturn(Optional.of(persisted));
            when(deviceRepository.existsByNameAndEnabledTrueAndIdNot("Core router 2", id))
                    .thenReturn(false);
            when(deviceRepository.save(any(Device.class))).thenAnswer(invocation -> invocation.getArgument(0));

            Device result = service.update(id, update);

            assertEquals("192.0.2.20", result.getHost());
            assertEquals(8443, result.getPort());
            assertEquals(0, result.getConsecutiveFailures());
            verify(deviceRepository).flush();
            verify(incidentService).closeOpenIncident(id);
        }
    }

    @Test
    void deactivatesDeviceWithoutDeletingIt() {
        UUID id = Objects.requireNonNull(UUID.randomUUID());
        Device device = validDevice();
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            DeviceValidator validator = new DeviceValidator(
                    factory.getValidator(),
                    new AllowedTargetPolicy(List.of("192.0.2.0/24"), false)
            );
            DeviceService service = new DeviceService(
                    deviceRepository, validator, incidentService);
            when(deviceRepository.findById(id)).thenReturn(Optional.of(device));
            when(deviceRepository.save(Objects.requireNonNull(device))).thenReturn(device);

            service.deactivate(id);

            assertFalse(device.isEnabled());
            verify(deviceRepository).save(device);
            verify(deviceRepository, never()).deleteById(id);
            verify(incidentService).closeOpenIncident(id);
        }
    }

    @Test
    void rejectsUnknownDevice() {
        UUID id = Objects.requireNonNull(UUID.randomUUID());
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            DeviceValidator validator = new DeviceValidator(
                    factory.getValidator(),
                    new AllowedTargetPolicy(List.of("192.0.2.0/24"), false)
            );
            DeviceService service = new DeviceService(
                    deviceRepository, validator, incidentService);
            when(deviceRepository.findById(id)).thenReturn(Optional.empty());

            assertThrows(DeviceNotFoundException.class, () -> service.get(id));
        }
    }

    @Test
    void validatesThresholdsWithoutChangingExistingValues() {
        Device device = validDevice();
        assertEquals(new LatencyThresholds(20, 50, 100, 200), device.getLatencyThresholds());
        LatencyThresholds custom = new LatencyThresholds(10, 30, 60, 120);
        device.setLatencyThresholds(custom);
        for (LatencyThresholds invalid : List.of(
                new LatencyThresholds(0, 30, 60, 120),
                new LatencyThresholds(10, 10, 60, 120),
                new LatencyThresholds(10, 30, 120, 60),
                new LatencyThresholds(null, 30, 60, 120))) {
            assertThrows(DeviceValidationException.class, () -> device.setLatencyThresholds(invalid));
            assertEquals(custom, device.getLatencyThresholds());
        }
    }

    private static DeviceCreateRequest validRequest() {
        return new DeviceCreateRequest(
                "Core router",
                "192.0.2.10",
                null,
                DeviceType.ROUTER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );
    }

    private static Device validDevice() {
        DeviceCreateRequest request = validRequest();
        return new Device(
                request.name(),
                request.host(),
                request.type(),
                request.checkType(),
                request.port(),
                request.httpPath(),
                request.expectedStatus(),
                request.intervalSeconds(),
                request.timeoutMs()
        );
    }
}
