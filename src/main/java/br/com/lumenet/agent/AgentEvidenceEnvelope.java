package br.com.lumenet.agent;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import br.com.lumenet.device.AllowedTargetPolicy;

/**
 * Correlation checks only. The caller must authenticate and lock the binding,
 * command and current policy, then consume the command with the operation in
 * the same transaction. This class is not a transport or authorization boundary.
 */
public final class AgentEvidenceEnvelope {

    private static final Duration MAX_LIFETIME = Duration.ofSeconds(30);

    private AgentEvidenceEnvelope() {
    }

    public record Issued(UUID commandId, UUID checkId, UUID agentId, UUID siteId,
                         String targetCidr, String address, Instant issuedAt, Instant expiresAt) {
    }

    public record Received(UUID commandId, UUID checkId, UUID agentId, UUID siteId,
                           String address, String networkInterface, Instant commandExpiresAt) {
    }

    public record Validated(Instant issuedAt, Instant receivedAt, Instant validatedAt, Duration maximumAge) {
    }

    public static Validated validate(Issued issued, Received received, Instant serverReceivedAt,
                                     AllowedTargetPolicy policy) {
        if (issued == null || received == null || serverReceivedAt == null || policy == null
                || issued.commandId() == null || issued.checkId() == null || issued.agentId() == null
                || issued.siteId() == null || issued.issuedAt() == null || issued.expiresAt() == null
                || !issued.commandId().equals(received.commandId())
                || !issued.checkId().equals(received.checkId())
                || !issued.agentId().equals(received.agentId())
                || !issued.siteId().equals(received.siteId())
                || !issued.siteId().equals(AgentBindingService.DEFAULT_SITE)
                || !issued.expiresAt().equals(received.commandExpiresAt())
                || received.networkInterface() == null || received.networkInterface().isBlank()
                || received.networkInterface().length() > 255
                || !issued.expiresAt().isAfter(issued.issuedAt())
                || Duration.between(issued.issuedAt(), issued.expiresAt()).compareTo(MAX_LIFETIME) > 0
                || serverReceivedAt.isBefore(issued.issuedAt())
                || !serverReceivedAt.isBefore(issued.expiresAt())
                || !sameAddressInCidr(issued.address(), received.address(), issued.targetCidr())
                || !policy.isCidrAllowed(issued.targetCidr())) {
            throw new AgentSecurityException("Evidência ou comando inválido, expirado ou não autorizado");
        }
        return new Validated(issued.issuedAt(), serverReceivedAt, serverReceivedAt,
                Duration.between(issued.issuedAt(), serverReceivedAt));
    }

    private static boolean sameAddressInCidr(String expected, String actual, String cidr) {
        Long expectedIp = ipv4(expected);
        Long actualIp = ipv4(actual);
        if (expectedIp == null || !expectedIp.equals(actualIp) || cidr == null) {
            return false;
        }
        String[] parts = cidr.split("/", -1);
        if (parts.length != 2 || !parts[1].matches("0|[1-9][0-9]?")) {
            return false;
        }
        Long network = ipv4(parts[0]);
        int prefix = Integer.parseInt(parts[1]);
        if (network == null || prefix > 32) {
            return false;
        }
        long mask = prefix == 0 ? 0 : (0xffffffffL << (32 - prefix)) & 0xffffffffL;
        return (expectedIp & mask) == (network & mask);
    }

    private static Long ipv4(String address) {
        if (address == null) {
            return null;
        }
        String[] parts = address.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        long result = 0;
        for (String part : parts) {
            if (!part.matches("0|[1-9][0-9]{0,2}")) {
                return null;
            }
            int octet = Integer.parseInt(part);
            if (octet > 255) {
                return null;
            }
            result = (result << 8) | octet;
        }
        return result;
    }
}
