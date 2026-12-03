package br.com.lumenet.dashboard;

import java.util.UUID;

public record DeviceAvailabilityResponse(
        UUID deviceId,
        String deviceName,
        Double availabilityPercent
) {
}
