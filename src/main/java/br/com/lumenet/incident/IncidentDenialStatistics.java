package br.com.lumenet.incident;

import java.time.Instant;
import java.util.UUID;

public interface IncidentDenialStatistics {

    UUID getIncidentId();

    UUID getDeviceId();

    String getDeviceName();

    Instant getOpenedAtUtc();

    Long getDenialCount();
}
