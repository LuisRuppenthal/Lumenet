package br.com.lumenet.device;

import java.math.BigInteger;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

final class CidrRange {

    private final byte[] network;
    private final int prefixLength;
    private final boolean ipv6;

    private CidrRange(byte[] network, int prefixLength, boolean ipv6) {
        this.network = network.clone();
        this.prefixLength = prefixLength;
        this.ipv6 = ipv6;
    }

    static CidrRange parseConfigured(String value) {
        return parse(value, false);
    }

    static CidrRange parseLiteral(String value) {
        return parse(value, true);
    }

    private static CidrRange parse(String value, boolean literalOnly) {
        if (value == null || value.isBlank()) {
            return null;
        }

        String[] parts = value.trim().split("/", -1);
        if ((literalOnly && parts.length != 2)
                || parts.length > 2
                || parts[0].isBlank()
                || (parts.length == 2 && parts[1].isBlank())) {
            return null;
        }

        String addressText = parts[0].trim();
        if (literalOnly && !isIpLiteral(addressText)) {
            return null;
        }

        try {
            InetAddress address = InetAddress.getByName(addressText);
            if (parts.length == 2 && !parts[1].trim().matches("[0-9]+")) {
                return null;
            }
            int prefixLength = parts.length == 2
                    ? Integer.parseInt(parts[1].trim())
                    : address.getAddress().length * 8;
            int addressBits = address.getAddress().length * 8;
            if (prefixLength < 0 || prefixLength > addressBits) {
                return null;
            }
            return new CidrRange(
                    mask(address.getAddress(), prefixLength),
                    prefixLength,
                    address instanceof Inet6Address
            );
        } catch (Exception exception) {
            return null;
        }
    }

    private static boolean isIpLiteral(String value) {
        if (value.contains(":")) {
            return value.matches("[0-9a-fA-F:.]+");
        }
        String[] octets = value.split("\\.", -1);
        if (octets.length != 4) {
            return false;
        }
        for (String octet : octets) {
            if (octet.isEmpty() || !octet.matches("[0-9]{1,3}")) {
                return false;
            }
            if (octet.length() > 1 && octet.startsWith("0")) {
                return false;
            }
            try {
                if (Integer.parseInt(octet) > 255) {
                    return false;
                }
            } catch (NumberFormatException exception) {
                return false;
            }
        }
        return true;
    }

    boolean contains(InetAddress address) {
        if (ipv6 != (address instanceof Inet6Address)) {
            return false;
        }
        return Arrays.equals(network, mask(address.getAddress(), prefixLength));
    }

    int prefixLength() {
        return prefixLength;
    }

    boolean contains(CidrRange other) {
        return ipv6 == other.ipv6
                && prefixLength <= other.prefixLength
                && containsAddress(other.network);
    }

    CidrRange intersection(CidrRange other) {
        if (contains(other)) {
            return other;
        }
        if (other.contains(this)) {
            return this;
        }
        return null;
    }

    BigInteger addressCount() {
        return BigInteger.ONE.shiftLeft(network.length * 8 - prefixLength);
    }

    String normalizedCidr() {
        try {
            return InetAddress.getByAddress(network).getHostAddress() + "/" + prefixLength;
        } catch (UnknownHostException exception) {
            throw new IllegalStateException("O endereço CIDR calculado é inválido", exception);
        }
    }

    InetAddress addressAt(int index) {
        BigInteger address = new BigInteger(1, network).add(BigInteger.valueOf(index));
        byte[] source = address.toByteArray();
        byte[] result = new byte[network.length];
        int sourceOffset = Math.max(0, source.length - result.length);
        int copyLength = Math.min(source.length, result.length);
        System.arraycopy(source, sourceOffset, result, result.length - copyLength, copyLength);
        try {
            return InetAddress.getByAddress(result);
        } catch (UnknownHostException exception) {
            throw new IllegalStateException("O endereço CIDR calculado é inválido", exception);
        }
    }

    private boolean containsAddress(byte[] address) {
        return Arrays.equals(network, mask(address, prefixLength));
    }

    private static byte[] mask(byte[] address, int prefixLength) {
        byte[] masked = address.clone();
        int remaining = prefixLength;
        for (int index = 0; index < masked.length; index++) {
            if (remaining >= 8) {
                remaining -= 8;
            } else if (remaining > 0) {
                masked[index] &= (byte) (0xff << (8 - remaining));
                remaining = 0;
            } else {
                masked[index] = 0;
            }
        }
        return masked;
    }
}
