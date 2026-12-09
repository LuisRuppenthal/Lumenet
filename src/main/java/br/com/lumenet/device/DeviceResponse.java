package br.com.lumenet.device;

import java.time.Instant;
import java.util.UUID;

public record DeviceResponse(
        UUID id,
        String name,
        String host,
        String macAddress,
        DeviceType type,
        boolean enabled,
        CheckType checkType,
        Integer port,
        String httpPath,
        Integer expectedStatus,
        Integer intervalSeconds,
        Integer timeoutMs,
        Integer consecutiveFailures,
        Instant createdAtUtc
) {

    public static DeviceResponse from(Device device) {
        return new DeviceResponse(
                device.getId(),
                device.getName(),
                device.getHost(),
                device.getMacAddress(),
                device.getType(),
                device.isEnabled(),
                device.getCheckType(),
                device.getPort(),
                device.getHttpPath(),
                device.getExpectedStatus(),
                device.getIntervalSeconds(),
                device.getTimeoutMs(),
                device.getConsecutiveFailures(),
                device.getCreatedAtUtc()
        );
    }
}
