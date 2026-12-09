package br.com.lumenet.device;

public record DeviceMacRecoveryResult(String host, String message) {

    public boolean recovered() {
        return host != null;
    }
}
