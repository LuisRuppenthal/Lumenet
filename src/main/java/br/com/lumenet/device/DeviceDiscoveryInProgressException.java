package br.com.lumenet.device;

public class DeviceDiscoveryInProgressException extends RuntimeException {

    public DeviceDiscoveryInProgressException() {
        super("Já existe uma descoberta em andamento");
    }
}
