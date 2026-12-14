package br.com.lumenet.device;

import java.util.UUID;

import br.com.lumenet.incident.IncidentService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceService {

    private final DeviceRepository deviceRepository;
    private final DeviceValidator deviceValidator;
    private final IncidentService incidentService;

    public DeviceService(
            DeviceRepository deviceRepository,
            DeviceValidator deviceValidator,
            IncidentService incidentService
    ) {
        this.deviceRepository = deviceRepository;
        this.deviceValidator = deviceValidator;
        this.incidentService = incidentService;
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
        Device device = Device.withMacAddresses(
                request.name(),
                request.host(),
                request.allMacAddresses(),
                request.type(),
                request.checkType(),
                request.port(),
                request.httpPath(),
                request.expectedStatus(),
                request.intervalSeconds(),
                request.timeoutMs()
        );
        if (request.latencyThresholds() != null) {
            device.setLatencyThresholds(request.latencyThresholds());
        }
        return create(device);
    }

    @Transactional
    public Device create(Device device) {
        DeviceValidationResult validation = deviceValidator.validate(device);
        if (!validation.isValid()) {
            throw new DeviceValidationException(validation);
        }
        if (deviceRepository.existsByNameAndEnabledTrue(device.getName())) {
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

    @Transactional(readOnly = true)
    public Device get(@NonNull UUID id) {
        return deviceRepository.findById(id)
                .orElseThrow(() -> new DeviceNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public PagedDeviceResponse list(int page, int size) {
        if (page < 0) {
            throw new DevicePaginationException("A página deve ser maior ou igual a zero");
        }
        if (size < 1 || size > 1000) {
            throw new DevicePaginationException("O tamanho da página deve estar entre 1 e 1000");
        }

        Page<Device> result = deviceRepository.findAllByEnabledTrue(
                PageRequest.of(page, size, Sort.by("name").ascending())
        );
        return new PagedDeviceResponse(
                result.getContent().stream().map(DeviceResponse::from).toList(),
                result.getTotalElements(),
                result.hasNext() ? result.getNumber() + 1 : null
        );
    }

    @Transactional
    public Device update(@NonNull UUID id, DeviceCreateRequest request) {
        Device device = get(id);
        if (request == null) {
            throw new DeviceValidationException(
                    new DeviceValidationResult(java.util.Map.of(
                            "device",
                            java.util.List.of("O dispositivo é obrigatório")
                    ))
            );
        }
        if (deviceRepository.existsByNameAndEnabledTrueAndIdNot(request.name(), id)) {
            throw new DuplicateDeviceNameException(request.name());
        }

        if (request.latencyThresholds() != null) {
            device.setLatencyThresholds(request.latencyThresholds());
        }
        boolean operationalChange = device.update(request);
        DeviceValidationResult validation = deviceValidator.validate(device);
        if (!validation.isValid()) {
            throw new DeviceValidationException(validation);
        }

        try {
            Device savedDevice = deviceRepository.save(device);
            deviceRepository.flush();
            if (operationalChange) {
                incidentService.closeOpenIncident(id);
            }
            return savedDevice;
        } catch (DataIntegrityViolationException exception) {
            throw new DuplicateDeviceNameException(request.name());
        }
    }

    @Transactional
    public void deactivate(@NonNull UUID id) {
        Device device = get(id);
        device.deactivate();
        deviceRepository.save(device);
        incidentService.closeOpenIncident(id);
    }
}
