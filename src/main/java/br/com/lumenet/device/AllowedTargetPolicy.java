package br.com.lumenet.device;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class AllowedTargetPolicy {

    private static final Set<String> BLOCKED_METADATA_HOSTS = Set.of(
            "metadata.google.internal",
            "metadata.google",
            "metadata.azure.internal"
    );
    private static final byte[] AWS_IPV6_METADATA_ADDRESS = {
            (byte) 0xfd, 0x00, 0x0e, (byte) 0xc2,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x02, 0x54
    };

    private final List<Cidr> allowedCidrs;
    private final boolean allowLoopback;

    public AllowedTargetPolicy() {
        this(List.of(), false);
    }

    public AllowedTargetPolicy(List<String> allowedCidrs, boolean allowLoopback) {
        this.allowedCidrs = new ArrayList<>();
        for (String configuredCidr : allowedCidrs) {
            for (String cidr : configuredCidr.split(",")) {
                Cidr parsed = Cidr.parse(cidr.trim());
                if (parsed != null) {
                    this.allowedCidrs.add(parsed);
                }
            }
        }
        this.allowLoopback = allowLoopback;
    }

    public boolean isAllowed(String host) {
        return resolveTarget(host).isAllowed();
    }

    public String rejectionReason(String host) {
        return resolveTarget(host).rejectionReason();
    }

    public TargetResolution resolveTarget(String host) {
        if (host == null || host.trim().isEmpty()) {
            return new TargetResolution(List.of(), "O endereço não pode estar vazio");
        }

        String normalizedHost = host.trim();
        if (BLOCKED_METADATA_HOSTS.contains(normalizedHost.toLowerCase(Locale.ROOT))) {
            return new TargetResolution(
                    List.of(),
                    "Endereços de metadados de nuvem não são permitidos"
            );
        }

        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(normalizedHost);
        } catch (UnknownHostException exception) {
            return new TargetResolution(List.of(), "O endereço não pôde ser resolvido");
        }

        if (addresses.length == 0) {
            return new TargetResolution(List.of(), "O endereço não pôde ser resolvido");
        }

        for (InetAddress address : addresses) {
            if (isLinkLocal(address)) {
                return new TargetResolution(
                        List.of(),
                        "Endereços link-local não são permitidos"
                );
            }
            if (isCloudMetadataAddress(address)) {
                return new TargetResolution(
                        List.of(),
                        "Endereços de metadados de nuvem não são permitidos"
                );
            }
            if (isLoopback(address) && !allowLoopback) {
                return new TargetResolution(
                        List.of(),
                        "O endereço loopback só é permitido no perfil de desenvolvimento"
                );
            }
            if (!isInAllowedCidrs(address)) {
                return new TargetResolution(
                        List.of(),
                        "O endereço não está na lista de CIDRs permitidos"
                );
            }
        }
        return new TargetResolution(Arrays.asList(addresses), null);
    }

    public record TargetResolution(List<InetAddress> addresses, String rejectionReason) {

        public TargetResolution {
            addresses = List.copyOf(addresses);
        }

        public boolean isAllowed() {
            return rejectionReason == null;
        }
    }

    private boolean isInAllowedCidrs(InetAddress address) {
        if (allowedCidrs.isEmpty()) {
            return false;
        }
        for (Cidr cidr : allowedCidrs) {
            if (cidr.contains(address)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLoopback(InetAddress address) {
        return address.isLoopbackAddress();
    }

    private static boolean isLinkLocal(InetAddress address) {
        return address.isLinkLocalAddress();
    }

    private static boolean isCloudMetadataAddress(InetAddress address) {
        if (address instanceof Inet4Address) {
            byte[] bytes = address.getAddress();
            int first = Byte.toUnsignedInt(bytes[0]);
            int second = Byte.toUnsignedInt(bytes[1]);
            int third = Byte.toUnsignedInt(bytes[2]);
            int fourth = Byte.toUnsignedInt(bytes[3]);
            if (first == 169 && second == 254 && third == 169 && fourth == 254) {
                return true;
            }
            if (first == 169 && second == 254 && third == 170 && fourth == 2) {
                return true;
            }
            if (first == 100 && second == 100 && third == 100 && fourth == 200) {
                return true;
            }
            if (first == 192 && second == 0 && third == 0 && fourth == 192) {
                return true;
            }
        } else if (address instanceof Inet6Address) {
            return Arrays.equals(address.getAddress(), AWS_IPV6_METADATA_ADDRESS);
        }
        return false;
    }

    private record Cidr(byte[] network, int prefixLength, boolean ipv6) {

        private static Cidr parse(String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            try {
                String[] parts = value.split("/");
                InetAddress address = InetAddress.getByName(parts[0].trim());
                int prefixLength = parts.length == 2
                        ? Integer.parseInt(parts[1].trim())
                        : address.getAddress().length * 8;
                if (prefixLength < 0 || prefixLength > address.getAddress().length * 8) {
                    return null;
                }
                return new Cidr(mask(address.getAddress(), prefixLength),
                        prefixLength, address instanceof Inet6Address);
            } catch (Exception exception) {
                return null;
            }
        }

        private boolean contains(InetAddress address) {
            if (ipv6 != (address instanceof Inet6Address)) {
                return false;
            }
            byte[] candidate = mask(address.getAddress(), prefixLength);
            return Arrays.equals(network, candidate);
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
}
