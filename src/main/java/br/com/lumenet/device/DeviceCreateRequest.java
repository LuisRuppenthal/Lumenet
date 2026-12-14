package br.com.lumenet.device;

import java.util.ArrayList;
import java.util.List;

public record DeviceCreateRequest(
        String name,
        String host,
        String macAddress,
        List<String> macAddresses,
        DeviceType type,
        CheckType checkType,
        Integer port,
        String httpPath,
        Integer expectedStatus,
        Integer intervalSeconds,
        Integer timeoutMs,
        LatencyThresholds latencyThresholds
) {

    public DeviceCreateRequest(
            String name, String host, String macAddress, List<String> macAddresses,
            DeviceType type, CheckType checkType, Integer port, String httpPath,
            Integer expectedStatus, Integer intervalSeconds, Integer timeoutMs
    ) {
        this(name, host, macAddress, macAddresses, type, checkType, port, httpPath,
                expectedStatus, intervalSeconds, timeoutMs, null);
    }

    public DeviceCreateRequest(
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
        this(name, host, macAddress,
                macAddress == null ? List.of() : List.of(macAddress),
                type, checkType, port, httpPath, expectedStatus, intervalSeconds, timeoutMs);
    }

    public List<String> allMacAddresses() {
        List<String> addresses = new ArrayList<>();
        if (macAddress != null) {
            addresses.add(macAddress);
        }
        if (macAddresses != null) {
            addresses.addAll(macAddresses);
        }
        return addresses;
    }
}
