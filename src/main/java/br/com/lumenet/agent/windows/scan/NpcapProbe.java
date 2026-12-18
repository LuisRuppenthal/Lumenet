package br.com.lumenet.agent.windows.scan;

import java.io.IOException;
import java.net.Inet4Address;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * Sonda experimental: o resultado é um candidato, não uma confirmação de
 * identidade. O chamador deve manter política e reserva durante toda a E/S.
 */
final class NpcapProbe {
    private static final long MAX_CLOCK_DRIFT_MILLIS = 25;

    private NpcapProbe() {
    }

    static Optional<Candidate> observe(CaptureFactory factory, ProbeAttempt.Control control,
                                       int interfaceIndex, Inet4Address local, Inet4Address target,
                                       byte[] localMac) throws IOException {
        Objects.requireNonNull(factory);
        Objects.requireNonNull(control);
        Objects.requireNonNull(local);
        Objects.requireNonNull(target);
        Objects.requireNonNull(localMac);
        if (interfaceIndex <= 0) {
            throw new IllegalArgumentException("Interface de rede inválida");
        }
        if (!control.withinBudget()) {
            return Optional.empty();
        }
        try (Capture capture = factory.open()) {
            while (control.withinBudget() && capture.next().isPresent()) {
                // Descartar quadros já disponíveis antes da solicitação.
            }
            if (!control.withinBudget()) {
                return Optional.empty();
            }
            long startNanos = System.nanoTime();
            long startMillis = System.currentTimeMillis();
            capture.sendRequest(localMac, local);
            while (control.withinBudget()) {
                Optional<NpcapNative.CapturedFrame> packet = capture.next();
                if (packet.isEmpty()) {
                    LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
                    continue;
                }
                long nowMillis = System.currentTimeMillis();
                long monotonicMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
                long wallMillis = nowMillis - startMillis;
                if (wallMillis < 0 || Math.abs(wallMillis - monotonicMillis) > MAX_CLOCK_DRIFT_MILLIS) {
                    throw new IOException("Relógio do host alterado durante a sonda");
                }
                var frame = packet.orElseThrow();
                Instant capturedAt = Instant.ofEpochSecond(frame.seconds(), frame.microseconds() * 1_000L);
                long capturedMillis = capturedAt.toEpochMilli();
                if (capturedMillis < startMillis || capturedMillis > nowMillis) {
                    continue;
                }
                var mac = ArpFrames.matchingReply(frame.bytes(), localMac, local, target);
                if (mac.isPresent()) {
                    return Optional.of(new Candidate(interfaceIndex, local, target, mac.orElseThrow(), capturedAt));
                }
            }
            return Optional.empty();
        }
    }

    @FunctionalInterface
    interface CaptureFactory {
        Capture open() throws IOException;
    }

    interface Capture extends AutoCloseable {
        void sendRequest(byte[] localMac, Inet4Address localAddress) throws IOException;

        Optional<NpcapNative.CapturedFrame> next() throws IOException;

        @Override
        void close() throws IOException;
    }

    record Candidate(int interfaceIndex, Inet4Address localAddress, Inet4Address target,
                     String macAddress, Instant capturedAt) {
    }
}
