package br.com.lumenet.check;

public record TcpCheckOutcome(
        boolean success,
        long latencyMs,
        String errorMessage,
        boolean attempted
) {

    public TcpCheckOutcome(boolean success, long latencyMs, String errorMessage) {
        this(success, latencyMs, errorMessage, true);
    }

    public boolean isSuccess() {
        return success;
    }

    public static TcpCheckOutcome successful(long latencyMs) {
        return new TcpCheckOutcome(true, latencyMs, null);
    }

    public static TcpCheckOutcome failed(long latencyMs, String errorMessage) {
        return new TcpCheckOutcome(false, latencyMs, errorMessage);
    }

    public static TcpCheckOutcome targetRejected(String errorMessage) {
        return new TcpCheckOutcome(false, 0, errorMessage, false);
    }
}
