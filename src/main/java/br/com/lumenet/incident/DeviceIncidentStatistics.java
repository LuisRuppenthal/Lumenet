package br.com.lumenet.incident;

import java.util.UUID;

public interface DeviceIncidentStatistics {

    UUID getDeviceId();

    String getDeviceName();

    Long getIncidentCount();
}
