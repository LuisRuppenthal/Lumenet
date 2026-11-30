package br.com.lumenet.check;

public record TcpCheckOutcome(boolean success, long latencyMs, String errorMessage) {

    public boolean isSuccess() {
        return success;
    }

    public static TcpCheckOutcome successful(long latencyMs) {
        return new TcpCheckOutcome(true, latencyMs, null);
    }

    public static TcpCheckOutcome failed(long latencyMs, String errorMessage) {
        return new TcpCheckOutcome(false, latencyMs, errorMessage);
    }
}
