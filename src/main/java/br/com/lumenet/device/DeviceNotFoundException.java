package br.com.lumenet.device;

import java.util.UUID;

public class DeviceNotFoundException extends RuntimeException {

    public DeviceNotFoundException(UUID id) {
        super("Dispositivo não encontrado: " + id);
    }
}
