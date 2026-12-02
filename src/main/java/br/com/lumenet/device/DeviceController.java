package br.com.lumenet.device;

import java.net.URI;
import java.util.Objects;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.lang.NonNull;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/devices")
public class DeviceController {

    private final DeviceService deviceService;

    public DeviceController(DeviceService deviceService) {
        this.deviceService = deviceService;
    }

    @PostMapping
    public ResponseEntity<DeviceResponse> create(@RequestBody DeviceCreateRequest request) {
        Device device = deviceService.create(request);
        URI location = Objects.requireNonNull(URI.create("/api/devices/" + device.getId()));
        return ResponseEntity.created(location).body(DeviceResponse.from(device));
    }

    @GetMapping("/{id}")
    public DeviceResponse get(@PathVariable @NonNull UUID id) {
        return DeviceResponse.from(deviceService.get(id));
    }

    @GetMapping
    public PagedDeviceResponse list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size
    ) {
        return deviceService.list(page, size);
    }

    @PutMapping("/{id}")
    public DeviceResponse update(
            @PathVariable @NonNull UUID id,
            @RequestBody DeviceCreateRequest request
    ) {
        return DeviceResponse.from(deviceService.update(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deactivate(@PathVariable @NonNull UUID id) {
        deviceService.deactivate(id);
        return ResponseEntity.noContent().build();
    }
}
