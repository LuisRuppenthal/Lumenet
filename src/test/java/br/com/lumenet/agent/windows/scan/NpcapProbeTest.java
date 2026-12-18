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
    private static final byte[] REPLY = HexFormat.of().parseHex(
            "02000000000102000000000208060001080006040002"
                    + "020000000002c0000202020000000001c0000201");
    private static final Inet4Address LOCAL = ipv4(192, 0, 2, 1);
    private static final Inet4Address TARGET = ipv4(192, 0, 2, 2);

    @Test
    void ignoresStaleFramesAndBindsCandidateToRequestedAddressAndInterface() throws IOException {
        FakeCapture capture = new FakeCapture();
        var result = NpcapProbe.observe(() -> capture, () -> true, 7, LOCAL, TARGET, LOCAL_MAC);

        assertTrue(capture.sent);
        assertTrue(capture.closed);
        assertEquals(2, capture.responses);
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
        assertTrue(NpcapProbe.observe(() -> capture, active::get, 7, LOCAL, TARGET, LOCAL_MAC).isEmpty());
        assertFalse(capture.sent);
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
                () -> NpcapProbe.observe(() -> capture, () -> true, 7, LOCAL, TARGET, LOCAL_MAC));
        assertEquals("Falha sintética", error.getMessage());
        assertTrue(capture.closed);
    }

    private static class FakeCapture implements NpcapProbe.Capture {
        boolean sent;
        boolean closed;
        int responses;

        @Override
        public void sendRequest(byte[] mac, Inet4Address local) throws IOException {
            sent = true;
        }

        @Override
        public Optional<NpcapNative.CapturedFrame> next() {
            if (!sent) {
                return Optional.empty();
            }
            Instant timestamp = Instant.now();
            if (responses++ == 0) {
                timestamp = timestamp.minusSeconds(1);
            }
            return Optional.of(new NpcapNative.CapturedFrame(REPLY, timestamp.getEpochSecond(),
                    timestamp.getNano() / 1_000));
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static Inet4Address ipv4(int a, int b, int c, int d) {
        try {
            return (Inet4Address) InetAddress.getByAddress(new byte[]{(byte) a, (byte) b, (byte) c, (byte) d});
        } catch (java.net.UnknownHostException exception) {
            throw new AssertionError(exception);
        }
    }
}
