package br.com.lumenet.device;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceService {

    private final DeviceRepository deviceRepository;
    private final DeviceValidator deviceValidator;

    public DeviceService(DeviceRepository deviceRepository, DeviceValidator deviceValidator) {
        this.deviceRepository = deviceRepository;
        this.deviceValidator = deviceValidator;
    }

    @Transactional
    public Device create(DeviceCreateRequest request) {
        if (request == null) {
            throw new DeviceValidationException(
                    new DeviceValidationResult(java.util.Map.of(
                            "device",
                            java.util.List.of("O dispositivo é obrigatório")
                    ))
            );
        }
        Device device = new Device(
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
        return create(device);
    }

    @Transactional
    public Device create(Device device) {
        DeviceValidationResult validation = deviceValidator.validate(device);
        if (!validation.isValid()) {
            throw new DeviceValidationException(validation);
        }
        if (deviceRepository.existsByName(device.getName())) {
            throw new DuplicateDeviceNameException(device.getName());
        }

        try {
            Device savedDevice = deviceRepository.save(device);
            deviceRepository.flush();
            return savedDevice;
        } catch (DataIntegrityViolationException exception) {
            throw new DuplicateDeviceNameException(device.getName());
        }
    }
}
