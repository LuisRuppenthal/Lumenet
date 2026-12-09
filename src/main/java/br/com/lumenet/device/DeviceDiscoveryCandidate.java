package br.com.lumenet.device;

public record DeviceDiscoveryCandidate(String host, String macAddress) {
    public DeviceDiscoveryCandidate(String host) {
        this(host, null);
    }
}
