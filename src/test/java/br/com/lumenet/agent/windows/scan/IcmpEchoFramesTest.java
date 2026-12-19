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

class IcmpEchoFramesTest {
    private static final byte[] LOCAL_MAC = HexFormat.of().parseHex("020000000001");
    private static final byte[] TARGET_MAC = HexFormat.of().parseHex("020000000002");
    private static final byte[] CHALLENGE = HexFormat.of().parseHex("000102030405060708090a0b0c0d0e0f");
    private static final Inet4Address LOCAL_IP = ipv4(192, 0, 2, 1);
    private static final Inet4Address TARGET_IP = ipv4(192, 0, 2, 2);

    @Test
    void buildsAnEchoRequestWithChecksumsAndTheFullChallenge() {
        byte[] frame = IcmpEchoFrames.request(LOCAL_MAC, TARGET_MAC, LOCAL_IP, TARGET_IP, CHALLENGE);
        assertArrayEquals(TARGET_MAC, Arrays.copyOfRange(frame, 0, 6));
        assertArrayEquals(LOCAL_MAC, Arrays.copyOfRange(frame, 6, 12));
        assertArrayEquals(LOCAL_IP.getAddress(), Arrays.copyOfRange(frame, 26, 30));
        assertArrayEquals(TARGET_IP.getAddress(), Arrays.copyOfRange(frame, 30, 34));
        assertArrayEquals(CHALLENGE, Arrays.copyOfRange(frame, 42, 58));
        assertEquals(8, Byte.toUnsignedInt(frame[34]));
        assertEquals(0, checksum(frame, 14, 20));
        assertEquals(0, checksum(frame, 34, 24));
    }

    @Test
    void acceptsOnlyAnEchoReplyForTheExactChallengeAndAddressPair() {
        byte[] reply = reply(LOCAL_MAC, TARGET_MAC, LOCAL_IP, TARGET_IP, CHALLENGE, true);
        assertEquals(Optional.of("02:00:00:00:00:02"),
                IcmpEchoFrames.matchingReply(reply, LOCAL_MAC, TARGET_MAC, LOCAL_IP, TARGET_IP, CHALLENGE));
        assertTrue(IcmpEchoFrames.matchingReply(reply, LOCAL_MAC, TARGET_MAC, LOCAL_IP, TARGET_IP,
                new byte[CHALLENGE.length]).isEmpty());
        assertTrue(IcmpEchoFrames.matchingReply(reply, TARGET_MAC, LOCAL_MAC, LOCAL_IP, TARGET_IP,
                CHALLENGE).isEmpty());
        assertTrue(IcmpEchoFrames.matchingReply(Arrays.copyOf(reply, 57), LOCAL_MAC, TARGET_MAC,
                LOCAL_IP, TARGET_IP, CHALLENGE).isEmpty());
    }

    @Test
    void rejectsCorruptChecksumsAndUnusableMacAddresses() {
        byte[] badChecksum = reply(LOCAL_MAC, TARGET_MAC, LOCAL_IP, TARGET_IP, CHALLENGE, true);
        badChecksum[24] ^= 1;
        assertTrue(IcmpEchoFrames.matchingReply(badChecksum, LOCAL_MAC, TARGET_MAC,
                LOCAL_IP, TARGET_IP, CHALLENGE).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> IcmpEchoFrames.request(
                new byte[6], TARGET_MAC, LOCAL_IP, TARGET_IP, CHALLENGE));
        assertThrows(IllegalArgumentException.class, () -> IcmpEchoFrames.request(
                LOCAL_MAC, TARGET_MAC, LOCAL_IP, TARGET_IP, new byte[8]));
    }

    static byte[] reply(byte[] localMac, byte[] targetMac, Inet4Address localIp,
                        Inet4Address targetIp, byte[] challenge, boolean preserveChallenge) {
        byte[] frame = IcmpEchoFrames.request(localMac, targetMac, localIp, targetIp, challenge);
        System.arraycopy(localMac, 0, frame, 0, 6);
        System.arraycopy(targetMac, 0, frame, 6, 6);
        System.arraycopy(targetIp.getAddress(), 0, frame, 26, 4);
        System.arraycopy(localIp.getAddress(), 0, frame, 30, 4);
        frame[24] = 0;
        frame[25] = 0;
        frame[34] = 0;
        if (!preserveChallenge) {
            frame[42] ^= 1;
        }
        writeChecksum(frame, 24, 14, 20);
        writeChecksum(frame, 36, 34, 24);
        return frame;
    }

    private static void writeChecksum(byte[] bytes, int checksumOffset, int start, int length) {
        bytes[checksumOffset] = 0;
        bytes[checksumOffset + 1] = 0;
        int checksum = checksum(bytes, start, length);
        bytes[checksumOffset] = (byte) (checksum >>> 8);
        bytes[checksumOffset + 1] = (byte) checksum;
    }

    private static int checksum(byte[] bytes, int offset, int length) {
        long sum = 0;
        for (int index = offset; index < offset + length; index += 2) {
            int word = Byte.toUnsignedInt(bytes[index]) << 8;
            if (index + 1 < offset + length) {
                word |= Byte.toUnsignedInt(bytes[index + 1]);
            }
            sum += word;
        }
        while ((sum >>> 16) != 0) {
            sum = (sum & 0xffff) + (sum >>> 16);
        }
        return (int) (~sum) & 0xffff;
    }

    private static Inet4Address ipv4(int a, int b, int c, int d) {
        try {
            return (Inet4Address) InetAddress.getByAddress(new byte[]{(byte) a, (byte) b, (byte) c, (byte) d});
        } catch (java.net.UnknownHostException exception) {
            throw new AssertionError(exception);
        }
    }
}
