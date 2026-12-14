package br.com.lumenet.device;

import java.math.BigInteger;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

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

    private final Supplier<List<CidrRange>> allowedCidrs;
    private final boolean allowLoopback;

    public AllowedTargetPolicy() {
        this(List.of(), false);
    }

    public AllowedTargetPolicy(List<String> allowedCidrs, boolean allowLoopback) {
        this(() -> parseConfiguredCidrs(allowedCidrs), allowLoopback);
    }

    public AllowedTargetPolicy(
            AllowedTargetCidrRepository allowedTargetCidrRepository,
            boolean allowLoopback
    ) {
        this(() -> allowedTargetCidrRepository.findAll().stream()
                .map(AllowedTargetCidr::getCidr)
                .map(AllowedTargetPolicy::parsePersistedCidr)
                .toList(), allowLoopback);
    }

    private AllowedTargetPolicy(
            Supplier<List<CidrRange>> allowedCidrs,
            boolean allowLoopback
    ) {
        this.allowedCidrs = allowedCidrs;
        this.allowLoopback = allowLoopback;
    }

    private static List<CidrRange> parseConfiguredCidrs(List<String> configuredCidrs) {
        List<CidrRange> parsedCidrs = new ArrayList<>();
        for (String configuredCidr : configuredCidrs) {
            for (String cidr : configuredCidr.split(",")) {
                CidrRange parsed = CidrRange.parseConfigured(cidr.trim());
                if (parsed != null) {
                    parsedCidrs.add(parsed);
                }
            }
        }
        return List.copyOf(parsedCidrs);
    }

    private static CidrRange parsePersistedCidr(String value) {
        CidrRange cidr = CidrRange.parseLiteral(value);
        if (cidr == null) {
            throw new IllegalStateException("A política persistida contém um CIDR inválido");
        }
        return cidr;
    }

    public boolean isAllowed(String host) {
        return resolveTarget(host).isAllowed();
    }

    public boolean hasAllowedCidrs() {
        return !allowedCidrs.get().isEmpty();
    }

    List<CidrRange> allowedRanges() {
        return List.copyOf(allowedCidrs.get());
    }

    public boolean isCidrContainedInAllowedNetwork(String value) {
        CidrRange requested = CidrRange.parseLiteral(value);
        if (requested == null) {
            return false;
        }
        return allowedCidrs.get().stream().anyMatch(allowed -> allowed.contains(requested));
    }

    public boolean isCidrAllowed(String value) {
        CidrRange requested = CidrRange.parseLiteral(value);
        if (requested == null || requested.addressCount().compareTo(BigInteger.valueOf(256)) > 0
                || allowedCidrs.get().stream().noneMatch(allowed -> allowed.contains(requested))) {
            return false;
        }
        for (int index = 0; index < requested.addressCount().intValue(); index++) {
            if (isBlockedByRn02(requested.addressAt(index))) {
                return false;
            }
        }
        return true;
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

        List<CidrRange> currentAllowedCidrs = allowedCidrs.get();
        for (InetAddress address : addresses) {
            String rejectionReason = rejectionReason(address);
            if (rejectionReason != null) {
                return new TargetResolution(List.of(), rejectionReason);
            }
            if (!isInAllowedCidrs(address, currentAllowedCidrs)) {
                return new TargetResolution(
                        List.of(),
                        "O endereço não está na lista de CIDRs permitidos"
                );
            }
        }
        return new TargetResolution(Arrays.asList(addresses), null);
    }

    boolean isBlockedByRn02(InetAddress address) {
        return rejectionReason(address) != null;
    }

    private String rejectionReason(InetAddress address) {
        if (isLinkLocal(address)) {
            return "Endereços link-local não são permitidos";
        }
        if (isCloudMetadataAddress(address)) {
            return "Endereços de metadados de nuvem não são permitidos";
        }
        if (isLoopback(address) && !allowLoopback) {
            return "O endereço loopback só é permitido no perfil de desenvolvimento";
        }
        return null;
    }

    public record TargetResolution(List<InetAddress> addresses, String rejectionReason) {

        public TargetResolution {
            addresses = List.copyOf(addresses);
        }

        public boolean isAllowed() {
            return rejectionReason == null;
        }
    }

    private boolean isInAllowedCidrs(InetAddress address, List<CidrRange> currentAllowedCidrs) {
        for (CidrRange cidr : currentAllowedCidrs) {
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

}
