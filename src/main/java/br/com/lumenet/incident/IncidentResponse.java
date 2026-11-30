package br.com.lumenet.incident;

import java.time.Instant;
import java.util.UUID;

public record IncidentResponse(
        UUID id,
        UUID deviceId,
        Instant openedAtUtc,
        Instant closedAtUtc,
        IncidentStatus status
) {

    public static IncidentResponse from(Incident incident) {
        return new IncidentResponse(
                incident.getId(),
                incident.getDeviceId(),
                incident.getOpenedAtUtc(),
                incident.getClosedAtUtc(),
                incident.getStatus()
        );
    }
}
