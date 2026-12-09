package br.com.lumenet.device;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

@Component
public class DeviceCidrResolver {

    private final AllowedTargetCidrRepository repository;

    public DeviceCidrResolver(AllowedTargetCidrRepository repository) {
        this.repository = repository;
    }

    public Map<String, String> resolveCidrs(List<String> hosts) {
        List<CidrEntry> cidrs = repository.findAll().stream()
                .map(AllowedTargetCidr::getCidr)
                .map(cidr -> new CidrEntry(cidr, CidrRange.parseLiteral(cidr)))
                .filter(entry -> entry.range() != null)
                .sorted(Comparator.comparingInt(
                        (CidrEntry entry) -> entry.range().prefixLength()
                ).reversed())
                .toList();

        return hosts.stream()
                .filter(Objects::nonNull)
                .distinct()
                .map(host -> resolveCidr(host, cidrs))
                .filter(entry -> entry.cidr() != null)
                .collect(Collectors.toUnmodifiableMap(
                        HostCidr::host,
                        HostCidr::cidr
                ));
    }

    private HostCidr resolveCidr(String host, List<CidrEntry> cidrs) {
        String suffix = host.contains(":") ? "/128" : "/32";
        CidrRange address = CidrRange.parseLiteral(host + suffix);
        if (address == null) {
            return new HostCidr(host, null);
        }
        String cidr = cidrs.stream()
                .filter(entry -> entry.range().contains(address))
                .map(CidrEntry::cidr)
                .findFirst()
                .orElse(null);
        return new HostCidr(host, cidr);
    }

    private record CidrEntry(String cidr, CidrRange range) {
    }

    private record HostCidr(String host, String cidr) {
    }
}
