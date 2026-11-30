package br.com.lumenet.device;

public class DeviceValidationException extends RuntimeException {

    private final DeviceValidationResult result;

    public DeviceValidationException(DeviceValidationResult result) {
        super("Dados do dispositivo inválidos");
        this.result = result;
    }

    public DeviceValidationResult getResult() {
        return result;
    }
}
