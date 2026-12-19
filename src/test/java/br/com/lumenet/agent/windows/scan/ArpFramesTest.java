package br.com.lumenet.agent.windows.scan;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ArpFramesTest {
    private static final byte[] LOCAL = HexFormat.of().parseHex("020000000001");
    private static final Inet4Address LOCAL_IP = ipv4(192, 0, 2, 1);
    private static final Inet4Address TARGET_IP = ipv4(192, 0, 2, 2);

    @Test
    void buildsRequestForTheSpecifiedAddresses() {
        byte[] expected = HexFormat.of().parseHex(
                "ffffffffffff02000000000108060001080006040001"
                + "020000000001c0000201000000000000c0000202");
        assertArrayEquals(expected, ArpFrames.request(LOCAL, LOCAL_IP, TARGET_IP));
    }

    @Test
    void acceptsMatchingUnicastReplyWithEthernetPadding() {
        byte[] frame = Arrays.copyOf(reply(), 60);
        assertEquals(Optional.of("02:00:00:00:00:02"),
                ArpFrames.matchingReply(frame, LOCAL, LOCAL_IP, TARGET_IP));
    }

    @Test
    void rejectsTruncatedMismatchedAndMalformedFrames() {
        byte[] valid = reply();
        assertTrue(ArpFrames.matchingReply(Arrays.copyOf(valid, 41), LOCAL, LOCAL_IP, TARGET_IP).isEmpty());
        for (int offset : new int[]{0, 6, 12, 14, 15, 16, 17, 18, 19, 20, 21, 22, 28, 32, 38}) {
            byte[] altered = valid.clone();
            altered[offset] ^= 0x40;
            assertTrue(ArpFrames.matchingReply(altered, LOCAL, LOCAL_IP, TARGET_IP).isEmpty(),
                    "Campo alterado no byte " + offset);
        }
        byte[] multicast = valid.clone();
        multicast[6] |= 1;
        multicast[22] |= 1;
        assertTrue(ArpFrames.matchingReply(multicast, LOCAL, LOCAL_IP, TARGET_IP).isEmpty());
    }

    @Test
    void rejectsInvalidLocalMacInsteadOfCreatingARequest() {
        assertThrows(IllegalArgumentException.class,
                () -> ArpFrames.request(new byte[6], LOCAL_IP, TARGET_IP));
        assertThrows(IllegalArgumentException.class,
                () -> ArpFrames.matchingReply(reply(), new byte[5], LOCAL_IP, TARGET_IP));
    }

    private static byte[] reply() {
        return HexFormat.of().parseHex("02000000000102000000000208060001080006040002"
                + "020000000002c0000202020000000001c0000201");
    }

    private static Inet4Address ipv4(int a, int b, int c, int d) {
        try {
            return (Inet4Address) InetAddress.getByAddress(new byte[]{(byte) a, (byte) b, (byte) c, (byte) d});
        } catch (java.net.UnknownHostException exception) {
            throw new AssertionError(exception);
        }
    }
}
