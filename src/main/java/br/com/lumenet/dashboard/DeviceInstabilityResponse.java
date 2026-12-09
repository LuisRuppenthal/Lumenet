package br.com.lumenet.dashboard;

import java.util.UUID;

public record DeviceInstabilityResponse(
        UUID deviceId,
        String deviceName,
        String cidr,
        Long incidentCount
) {
}
