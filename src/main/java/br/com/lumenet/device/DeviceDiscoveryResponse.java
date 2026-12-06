package br.com.lumenet.device;

import java.util.List;

public record DeviceDiscoveryResponse(List<DeviceDiscoveryCandidate> candidates) {

    public DeviceDiscoveryResponse {
        candidates = List.copyOf(candidates);
    }
}
