package br.com.lumenet.device;

public record DeviceCreateRequest(
        String name,
        String host,
        String macAddress,
        DeviceType type,
        CheckType checkType,
        Integer port,
        String httpPath,
        Integer expectedStatus,
        Integer intervalSeconds,
        Integer timeoutMs
) {
}
