package br.com.lumenet.device;

public class DuplicateDeviceNameException extends RuntimeException {

    public DuplicateDeviceNameException(String name) {
        super("Já existe um dispositivo com o nome \"" + name + "\"");
    }
}
