package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.UUID;

public record IncidentDenialResponse(
        UUID incidentId,
        UUID deviceId,
        String deviceName,
        String cidr,
        Instant openedAtUtc,
        long denialCount
) {
}
