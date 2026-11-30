package br.com.lumenet.device;

import java.net.URI;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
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
        URI location = URI.create("/api/devices/" + device.getId());
        return ResponseEntity.created(location).body(DeviceResponse.from(device));
    }
}
