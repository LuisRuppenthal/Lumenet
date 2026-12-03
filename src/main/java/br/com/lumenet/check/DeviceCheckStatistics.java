package br.com.lumenet.check;

import java.util.UUID;

public interface DeviceCheckStatistics {

    UUID getDeviceId();

    String getDeviceName();

    Long getTotalChecks();

    Long getSuccessfulChecks();
}
