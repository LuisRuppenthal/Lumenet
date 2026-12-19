package br.com.lumenet.agent.windows.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class NpcapProbeTest {
    private static final byte[] LOCAL_MAC = HexFormat.of().parseHex("020000000001");
    private static final byte[] TARGET_MAC = HexFormat.of().parseHex("020000000002");
    private static final byte[] CHALLENGE = HexFormat.of().parseHex("000102030405060708090a0b0c0d0e0f");
    private static final byte[] REPLY = HexFormat.of().parseHex(
            "02000000000102000000000208060001080006040002"
                    + "020000000002c0000202020000000001c0000201");
    private static final Inet4Address LOCAL = ipv4(192, 0, 2, 1);
    private static final Inet4Address TARGET = ipv4(192, 0, 2, 2);

    @Test
    void ignoresStaleFramesAndBindsCandidateToRequestedAddressAndInterface() throws IOException {
        FakeCapture capture = new FakeCapture();
        var result = NpcapProbe.observe(() -> capture, () -> true, 7, LOCAL, TARGET, LOCAL_MAC,
                () -> CHALLENGE.clone());

        assertTrue(capture.sent);
        assertTrue(capture.echoSent);
        assertTrue(capture.closed);
        assertEquals(3, capture.responses);
        assertTrue(java.util.Arrays.equals(CHALLENGE, capture.challenge));
        var candidate = result.orElseThrow();
        assertEquals(7, candidate.interfaceIndex());
        assertEquals(LOCAL, candidate.localAddress());
        assertEquals(TARGET, candidate.target());
        assertEquals("02:00:00:00:00:02", candidate.macAddress());
    }

    @Test
    void cancellationBeforeSendingClosesCaptureWithoutTransmitting() throws IOException {
        AtomicBoolean active = new AtomicBoolean(true);
        FakeCapture capture = new FakeCapture() {
            @Override
            public Optional<NpcapNative.CapturedFrame> next() {
                active.set(false);
                return Optional.empty();
            }
        };
        assertTrue(NpcapProbe.observe(() -> capture, active::get, 7, LOCAL, TARGET, LOCAL_MAC,
                () -> CHALLENGE.clone()).isEmpty());
        assertFalse(capture.sent);
        assertFalse(capture.echoSent);
        assertTrue(capture.closed);
    }

    @Test
    void surfacesSendFailureAndClosesCapture() {
        FakeCapture capture = new FakeCapture() {
            @Override
            public void sendRequest(byte[] mac, Inet4Address local) throws IOException {
                throw new IOException("Falha sintética");
            }
        };
        IOException error = assertThrows(IOException.class,
                () -> NpcapProbe.observe(() -> capture, () -> true, 7, LOCAL, TARGET, LOCAL_MAC,
                        () -> CHALLENGE.clone()));
        assertEquals("Falha sintética", error.getMessage());
        assertTrue(capture.closed);
    }

    @Test
    void doesNotAcceptAnArpCandidateWithoutTheMatchingChallengeReply() throws IOException {
        long startedAt = System.nanoTime();
        FakeCapture capture = new FakeCapture() {
            @Override
            public Optional<NpcapNative.CapturedFrame> next() {
                if (!sent) {
                    return Optional.empty();
                }
                if (responses++ == 0) {
                    return Optional.of(frame(REPLY));
                }
                if (echoSent) {
                    return Optional.of(frame(IcmpEchoFramesTest.reply(
                            LOCAL_MAC, TARGET_MAC, LOCAL, TARGET, CHALLENGE, false)));
                }
                return Optional.empty();
            }
        };
        assertTrue(NpcapProbe.observe(() -> capture,
                () -> System.nanoTime() - startedAt < WindowsScan.MAX_PROBE_DURATION.toNanos(),
                7, LOCAL, TARGET, LOCAL_MAC, () -> CHALLENGE.clone()).isEmpty());
        assertTrue(capture.sent);
        assertTrue(capture.echoSent);
        assertTrue(capture.closed);
    }

    @Test
    void discardsChallengeRepliesAfterTheProbeControlExpires() throws IOException {
        AtomicBoolean expired = new AtomicBoolean();
        FakeCapture capture = new FakeCapture() {
            private int reads;

            @Override
            public Optional<NpcapNative.CapturedFrame> next() {
                if (!sent) {
                    return Optional.empty();
                }
                if (reads++ == 0) {
                    return Optional.of(frame(REPLY));
                }
                if (echoSent) {
                    var lateReply = frame(IcmpEchoFramesTest.reply(
                            LOCAL_MAC, TARGET_MAC, LOCAL, TARGET, challenge, true));
                    expired.set(true);
                    return Optional.of(lateReply);
                }
                return Optional.empty();
            }
        };
        assertTrue(NpcapProbe.observe(() -> capture, () -> !expired.get(), 7, LOCAL, TARGET,
                LOCAL_MAC, () -> CHALLENGE.clone()).isEmpty());
        assertTrue(capture.closed);
    }

    private static class FakeCapture implements NpcapProbe.Capture {
        boolean sent;
        boolean echoSent;
        boolean closed;
        int responses;
        byte[] challenge;

        @Override
        public void sendRequest(byte[] mac, Inet4Address local) throws IOException {
            sent = true;
        }

        @Override
        public void sendEchoRequest(byte[] localMac, byte[] targetMac, Inet4Address local,
                                    byte[] challenge) {
            echoSent = true;
            this.challenge = challenge.clone();
        }

        @Override
        public Optional<NpcapNative.CapturedFrame> next() {
            if (!sent) {
                return Optional.empty();
            }
            if (responses == 0) {
                responses++;
                Instant timestamp = Instant.now().minusSeconds(1);
                return Optional.of(frame(REPLY, timestamp));
            }
            if (responses == 1) {
                responses++;
                return Optional.of(frame(REPLY, Instant.now()));
            }
            if (echoSent) {
                responses++;
                return Optional.of(frame(IcmpEchoFramesTest.reply(
                        LOCAL_MAC, TARGET_MAC, LOCAL, TARGET, challenge, true), Instant.now()));
            }
            return Optional.empty();
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static NpcapNative.CapturedFrame frame(byte[] bytes) {
        return frame(bytes, Instant.now());
    }

    private static NpcapNative.CapturedFrame frame(byte[] bytes, Instant timestamp) {
        return new NpcapNative.CapturedFrame(bytes, timestamp.getEpochSecond(), timestamp.getNano() / 1_000);
    }

    private static Inet4Address ipv4(int a, int b, int c, int d) {
        try {
            return (Inet4Address) InetAddress.getByAddress(new byte[]{(byte) a, (byte) b, (byte) c, (byte) d});
        } catch (java.net.UnknownHostException exception) {
            throw new AssertionError(exception);
        }
    }
}
