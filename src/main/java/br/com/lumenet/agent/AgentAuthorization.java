package br.com.lumenet.agent;

import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;

final class AgentAuthorization {

    record Binding(UUID id, UUID siteId, byte[] credentialHash, Instant expiresAt, Instant revokedAt) {
    }

    record Command(UUID id, UUID agentId, UUID siteId, String targetCidr,
                   Instant expiresAt, Instant consumedAt) {
    }

    static void requireValidBinding(Binding binding, byte[] presentedHash, UUID siteId, Instant now) {
        if (binding == null || presentedHash == null || binding.revokedAt() != null
                || !now.isBefore(binding.expiresAt())
                || !MessageDigest.isEqual(binding.credentialHash(), presentedHash)
                || !binding.siteId().equals(siteId)) {
            throw new AgentSecurityException("Agente ou comando inválido, expirado ou não autorizado");
        }
    }

    static void requireValid(
            Binding binding, byte[] presentedHash, UUID siteId, Command command, Instant now
    ) {
        requireValidBinding(binding, presentedHash, siteId, now);
        if (command == null || !command.agentId().equals(binding.id())
                || !command.siteId().equals(siteId)
                || command.consumedAt() != null || !now.isBefore(command.expiresAt())) {
            throw new AgentSecurityException("Agente ou comando inválido, expirado ou não autorizado");
        }
    }

    private AgentAuthorization() {
    }
}
