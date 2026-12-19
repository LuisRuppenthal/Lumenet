package br.com.lumenet.check;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/*
 * A trusted collector must bind the evidence to the check's actual remote IP
 * and verify its local interface. The current ARP resolver cannot establish
 * these properties or a server-measured age and must not construct it.
 */
public record IdentityEvidence(
        UUID checkId,
        String address,
        String macAddress,
        String networkInterface,
        String source,
        Instant observedAtUtc,
        Duration ageMeasuredByServer
) {
}
