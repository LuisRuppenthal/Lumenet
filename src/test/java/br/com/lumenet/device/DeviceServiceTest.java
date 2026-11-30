package br.com.lumenet.device;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceServiceTest {

    @Mock
    private DeviceRepository deviceRepository;

    @Test
    void createsValidDeviceAndReturnsPersistedDevice() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            DeviceValidator validator = new DeviceValidator(
                    factory.getValidator(),
                    new AllowedTargetPolicy(List.of("192.0.2.0/24"), false)
            );
            DeviceService service = new DeviceService(deviceRepository, validator);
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

    @Test
    void rejectsDuplicateNameBeforeSaving() {
        when(deviceRepository.existsByName("Core router")).thenReturn(true);

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            DeviceValidator validator = new DeviceValidator(
                    factory.getValidator(),
                    new AllowedTargetPolicy(List.of("192.0.2.0/24"), false)
            );
            DeviceService service = new DeviceService(deviceRepository, validator);
            DeviceCreateRequest request = validRequest();

            assertThrows(DuplicateDeviceNameException.class,
                    () -> service.create(request));
            verify(deviceRepository, never()).save(any(Device.class));
        }
    }

    private static DeviceCreateRequest validRequest() {
        return new DeviceCreateRequest(
                "Core router",
                "192.0.2.10",
                DeviceType.ROUTER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );
    }
}
