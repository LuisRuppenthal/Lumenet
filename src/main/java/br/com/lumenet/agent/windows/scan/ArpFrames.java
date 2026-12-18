package br.com.lumenet.agent.windows.scan;

import java.net.Inet4Address;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

/**
 * Codificação de quadros Ethernet/ARP, sem E/S de rede ou validação de idade.
 * Uma resposta correspondente, isoladamente, não confirma identidade.
 */
final class ArpFrames {
    private static final int ETHERNET_HEADER = 14;
    private static final int FRAME_LENGTH = 42;
    private static final int MAC_LENGTH = 6;

    private ArpFrames() {
    }

    static byte[] request(byte[] localMac, Inet4Address localIp, Inet4Address targetIp) {
        requireMac(localMac);
        Objects.requireNonNull(localIp);
        Objects.requireNonNull(targetIp);
        byte[] frame = new byte[FRAME_LENGTH];
        Arrays.fill(frame, 0, MAC_LENGTH, (byte) 0xff);
        System.arraycopy(localMac, 0, frame, 6, MAC_LENGTH);
        frame[12] = 0x08;
        frame[13] = 0x06;
        frame[15] = 1;
        frame[16] = 0x08;
        frame[18] = MAC_LENGTH;
        frame[19] = 4;
        frame[21] = 1;
        System.arraycopy(localMac, 0, frame, 22, MAC_LENGTH);
        System.arraycopy(localIp.getAddress(), 0, frame, 28, 4);
        System.arraycopy(targetIp.getAddress(), 0, frame, 38, 4);
        return frame;
    }

    static Optional<String> matchingReply(byte[] frame, byte[] localMac,
                                          Inet4Address localIp, Inet4Address targetIp) {
        Objects.requireNonNull(frame);
        requireMac(localMac);
        Objects.requireNonNull(localIp);
        Objects.requireNonNull(targetIp);
        if (frame.length < FRAME_LENGTH
                || !matches(frame, 0, localMac)
                || frame[12] != 0x08 || frame[13] != 0x06
                || frame[ETHERNET_HEADER] != 0 || frame[15] != 1
                || frame[16] != 0x08 || frame[17] != 0
                || frame[18] != MAC_LENGTH || frame[19] != 4
                || frame[20] != 0 || frame[21] != 2
                || !matches(frame, 28, targetIp.getAddress())
                || !matches(frame, 32, localMac)
                || !matches(frame, 38, localIp.getAddress())) {
            return Optional.empty();
        }
        byte[] sender = Arrays.copyOfRange(frame, 22, 28);
        if (!isUnicastMac(sender) || Arrays.equals(sender, localMac)
                || !matches(frame, 6, sender)) {
            return Optional.empty();
        }
        return Optional.of(HexFormat.ofDelimiter(":").withUpperCase().formatHex(sender));
    }

    private static boolean matches(byte[] frame, int offset, byte[] expected) {
        return Arrays.equals(frame, offset, offset + expected.length, expected, 0, expected.length);
    }

    private static void requireMac(byte[] mac) {
        Objects.requireNonNull(mac);
        if (mac.length != MAC_LENGTH || !isUnicastMac(mac)) {
            throw new IllegalArgumentException("Endereço MAC local inválido");
        }
    }

    private static boolean isUnicastMac(byte[] mac) {
        if ((mac[0] & 1) != 0) {
            return false;
        }
        for (byte value : mac) {
            if (value != 0) {
                return true;
            }
        }
        return false;
    }
}
