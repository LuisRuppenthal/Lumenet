package br.com.lumenet.agent.windows.scan;

import java.io.IOException;
import java.net.Inet4Address;
import java.security.SecureRandom;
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
    private static final SecureRandom CHALLENGE_RANDOM = new SecureRandom();

    private NpcapProbe() {
    }

    static Optional<Candidate> observe(CaptureFactory factory, ProbeAttempt.Control control,
                                       int interfaceIndex, Inet4Address local, Inet4Address target,
                                       byte[] localMac) throws IOException {
        return observe(factory, control, interfaceIndex, local, target, localMac,
                NpcapProbe::newChallenge);
    }

    static Optional<Candidate> observe(CaptureFactory factory, ProbeAttempt.Control control,
                                       int interfaceIndex, Inet4Address local, Inet4Address target,
                                       byte[] localMac, ChallengeSource challengeSource) throws IOException {
        Objects.requireNonNull(factory);
        Objects.requireNonNull(control);
        Objects.requireNonNull(local);
        Objects.requireNonNull(target);
        Objects.requireNonNull(localMac);
        Objects.requireNonNull(challengeSource);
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
            long arpStartNanos = System.nanoTime();
            long arpStartMillis = System.currentTimeMillis();
            capture.sendRequest(localMac, local);
            while (control.withinBudget()) {
                Optional<NpcapNative.CapturedFrame> packet = capture.next();
                if (!control.withinBudget()) {
                    return Optional.empty();
                }
                if (packet.isEmpty()) {
                    LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
                    continue;
                }
                long nowMillis = System.currentTimeMillis();
                long monotonicMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - arpStartNanos);
                long wallMillis = nowMillis - arpStartMillis;
                if (wallMillis < 0 || Math.abs(wallMillis - monotonicMillis) > MAX_CLOCK_DRIFT_MILLIS) {
                    throw new IOException("Relógio do host alterado durante a sonda");
                }
                var frame = packet.orElseThrow();
                Instant capturedAt = Instant.ofEpochSecond(frame.seconds(), frame.microseconds() * 1_000L);
                long capturedMillis = capturedAt.toEpochMilli();
                if (capturedMillis < arpStartMillis || capturedMillis > nowMillis) {
                    continue;
                }
                var mac = ArpFrames.matchingReply(frame.bytes(), localMac, local, target);
                if (mac.isPresent()) {
                    if (!control.withinBudget()) {
                        return Optional.empty();
                    }
                    byte[] targetMac = java.util.HexFormat.of().parseHex(mac.orElseThrow().replace(":", ""));
                    byte[] challenge = challengeSource.nextChallenge();
                    if (challenge == null || challenge.length != IcmpEchoFrames.CHALLENGE_LENGTH) {
                        throw new IOException("Fonte de desafio ICMP inválida");
                    }
                    long challengeStartNanos = System.nanoTime();
                    long challengeStartMillis = System.currentTimeMillis();
                    capture.sendEchoRequest(localMac, targetMac, local, challenge);
                    while (control.withinBudget()) {
                        Optional<NpcapNative.CapturedFrame> reply = capture.next();
                        if (!control.withinBudget()) {
                            return Optional.empty();
                        }
                        if (reply.isEmpty()) {
                            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
                            continue;
                        }
                        nowMillis = System.currentTimeMillis();
                        monotonicMillis = TimeUnit.NANOSECONDS.toMillis(
                                System.nanoTime() - challengeStartNanos);
                        wallMillis = nowMillis - challengeStartMillis;
                        if (wallMillis < 0 || Math.abs(wallMillis - monotonicMillis) > MAX_CLOCK_DRIFT_MILLIS) {
                            throw new IOException("Relógio do host alterado durante a sonda");
                        }
                        var response = reply.orElseThrow();
                        Instant responseAt = Instant.ofEpochSecond(response.seconds(),
                                response.microseconds() * 1_000L);
                        capturedMillis = responseAt.toEpochMilli();
                        if (capturedMillis < challengeStartMillis || capturedMillis > nowMillis) {
                            continue;
                        }
                        var matchingMac = IcmpEchoFrames.matchingReply(response.bytes(), localMac, targetMac,
                                local, target, challenge);
                        if (matchingMac.isPresent()) {
                            return Optional.of(new Candidate(interfaceIndex, local, target,
                                    matchingMac.orElseThrow(), responseAt));
                        }
                    }
                    return Optional.empty();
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

        void sendEchoRequest(byte[] localMac, byte[] targetMac, Inet4Address localAddress,
                             byte[] challenge) throws IOException;

        Optional<NpcapNative.CapturedFrame> next() throws IOException;

        @Override
        void close() throws IOException;
    }

    @FunctionalInterface
    interface ChallengeSource {
        byte[] nextChallenge();
    }

    private static byte[] newChallenge() {
        byte[] challenge = new byte[IcmpEchoFrames.CHALLENGE_LENGTH];
        CHALLENGE_RANDOM.nextBytes(challenge);
        return challenge;
    }

    record Candidate(int interfaceIndex, Inet4Address localAddress, Inet4Address target,
                     String macAddress, Instant capturedAt) {
    }
}
