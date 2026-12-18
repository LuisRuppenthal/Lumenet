package br.com.lumenet.agent.windows.scan;

import java.net.Inet4Address;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * Codificação e validação de ICMP Echo em quadros Ethernet, sem E/S de rede.
 */
final class IcmpEchoFrames {
    static final int CHALLENGE_LENGTH = 16;
    private static final int ETHERNET_HEADER_LENGTH = 14;
    private static final int IPV4_HEADER_LENGTH = 20;
    private static final int ICMP_HEADER_LENGTH = 8;
    private static final int MAC_LENGTH = 6;

    private IcmpEchoFrames() {
    }

    static byte[] request(byte[] localMac, byte[] targetMac, Inet4Address localIp,
                          Inet4Address targetIp, byte[] challenge) {
        requireMac(localMac);
        requireMac(targetMac);
        Objects.requireNonNull(localIp);
        Objects.requireNonNull(targetIp);
        requireChallenge(challenge);

        int ipLength = IPV4_HEADER_LENGTH + ICMP_HEADER_LENGTH + challenge.length;
        byte[] frame = new byte[ETHERNET_HEADER_LENGTH + ipLength];
        System.arraycopy(targetMac, 0, frame, 0, MAC_LENGTH);
        System.arraycopy(localMac, 0, frame, 6, MAC_LENGTH);
        frame[12] = 0x08;
        frame[13] = 0x00;

        int ip = ETHERNET_HEADER_LENGTH;
        frame[ip] = 0x45;
        writeShort(frame, ip + 2, ipLength);
        writeShort(frame, ip + 4, challenge[0] << 8 | challenge[1] & 0xff);
        frame[ip + 8] = 64;
        frame[ip + 9] = 1;
        System.arraycopy(localIp.getAddress(), 0, frame, ip + 12, 4);
        System.arraycopy(targetIp.getAddress(), 0, frame, ip + 16, 4);
        writeShort(frame, ip + 10, checksum(frame, ip, IPV4_HEADER_LENGTH));

        int icmp = ip + IPV4_HEADER_LENGTH;
        frame[icmp] = 8;
        writeShort(frame, icmp + 4, challenge[2] << 8 | challenge[3] & 0xff);
        System.arraycopy(challenge, 0, frame, icmp + ICMP_HEADER_LENGTH, challenge.length);
        writeShort(frame, icmp + 2, checksum(frame, icmp, ICMP_HEADER_LENGTH + challenge.length));
        return frame;
    }

    static Optional<String> matchingReply(byte[] frame, byte[] localMac, byte[] targetMac,
                                          Inet4Address localIp, Inet4Address targetIp,
                                          byte[] challenge) {
        Objects.requireNonNull(frame);
        requireMac(localMac);
        requireMac(targetMac);
        Objects.requireNonNull(localIp);
        Objects.requireNonNull(targetIp);
        requireChallenge(challenge);

        if (frame.length < ETHERNET_HEADER_LENGTH + IPV4_HEADER_LENGTH + ICMP_HEADER_LENGTH + challenge.length
                || !matches(frame, 0, localMac) || !matches(frame, 6, targetMac)
                || frame[12] != 0x08 || frame[13] != 0x00) {
            return Optional.empty();
        }

        int ip = ETHERNET_HEADER_LENGTH;
        int versionAndLength = Byte.toUnsignedInt(frame[ip]);
        int headerLength = (versionAndLength & 0x0f) * 4;
        int totalLength = readUnsignedShort(frame, ip + 2);
        if ((versionAndLength >>> 4) != 4 || headerLength < IPV4_HEADER_LENGTH
                || totalLength < headerLength + ICMP_HEADER_LENGTH + challenge.length
                || totalLength > frame.length - ETHERNET_HEADER_LENGTH
                || frame[ip + 9] != 1
                || (readUnsignedShort(frame, ip + 6) & 0x3fff) != 0
                || !matches(frame, ip + 12, targetIp.getAddress())
                || !matches(frame, ip + 16, localIp.getAddress())
                || checksum(frame, ip, headerLength) != 0) {
            return Optional.empty();
        }

        int icmp = ip + headerLength;
        int icmpLength = totalLength - headerLength;
        if (frame[icmp] != 0 || frame[icmp + 1] != 0
                || readUnsignedShort(frame, icmp + 4) != (challenge[2] << 8 | challenge[3] & 0xff)
                || !matches(frame, icmp + ICMP_HEADER_LENGTH, challenge)
                || checksum(frame, icmp, icmpLength) != 0) {
            return Optional.empty();
        }
        return Optional.of(macAddress(targetMac));
    }

    private static String macAddress(byte[] mac) {
        return java.util.HexFormat.ofDelimiter(":").withUpperCase().formatHex(mac);
    }

    private static int checksum(byte[] bytes, int offset, int length) {
        long sum = 0;
        int end = offset + length;
        for (int index = offset; index < end; index += 2) {
            int word = Byte.toUnsignedInt(bytes[index]) << 8;
            if (index + 1 < end) {
                word |= Byte.toUnsignedInt(bytes[index + 1]);
            }
            sum += word;
        }
        while ((sum >>> 16) != 0) {
            sum = (sum & 0xffff) + (sum >>> 16);
        }
        return (int) (~sum) & 0xffff;
    }

    private static int readUnsignedShort(byte[] bytes, int offset) {
        return Byte.toUnsignedInt(bytes[offset]) << 8 | Byte.toUnsignedInt(bytes[offset + 1]);
    }

    private static void writeShort(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) (value >>> 8);
        bytes[offset + 1] = (byte) value;
    }

    private static boolean matches(byte[] bytes, int offset, byte[] expected) {
        return Arrays.equals(bytes, offset, offset + expected.length, expected, 0, expected.length);
    }

    private static void requireChallenge(byte[] challenge) {
        Objects.requireNonNull(challenge);
        if (challenge.length != CHALLENGE_LENGTH) {
            throw new IllegalArgumentException("Desafio ICMP inválido");
        }
    }

    private static void requireMac(byte[] mac) {
        Objects.requireNonNull(mac);
        if (mac.length != MAC_LENGTH || (mac[0] & 1) != 0
                || Arrays.equals(mac, new byte[MAC_LENGTH])) {
            throw new IllegalArgumentException("Endereço MAC inválido");
        }
    }
}
