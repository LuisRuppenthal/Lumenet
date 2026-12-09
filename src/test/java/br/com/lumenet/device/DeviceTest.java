package br.com.lumenet.device;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceTest {

    @Test
    void createsDeviceWithRequiredFieldsAndSafeDefaults() {
        Device device = new Device(
                "Core router",
                "192.0.2.10",
                DeviceType.ROUTER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );

        assertEquals("Core router", device.getName());
        assertEquals("192.0.2.10", device.getHost());
        assertEquals(DeviceType.ROUTER, device.getType());
        assertEquals(CheckType.TCP, device.getCheckType());
        assertEquals(443, device.getPort());
        assertEquals(10, device.getIntervalSeconds());
        assertEquals(1000, device.getTimeoutMs());
        assertEquals(0, device.getConsecutiveFailures());
        assertTrue(device.isEnabled());
    }

    @Test
    void initializesPersistenceTimestampBeforeInsert() {
        Device device = new Device(
                "Public site",
                "203.0.113.20",
                DeviceType.SITE,
                CheckType.HTTP,
                80,
                "/health",
                200,
                30,
                2000
        );

        device.initializeDefaults();

        assertNotNull(device.getCreatedAtUtc());
        assertEquals("/health", device.getHttpPath());
        assertEquals(200, device.getExpectedStatus());
    }

    @Test
    void normalizesAndDeduplicatesMacAliasesAcrossInterfaces() {
        Device device = Device.withMacAddresses(
                "Workstation",
                "192.0.2.10",
                List.of(
                        "aa-bb-cc-dd-ee-01",
                        "AA:BB:CC:DD:EE:01",
                        "11:22:33:44:55:66"
                ),
                DeviceType.COMPUTER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );

        assertEquals(
                List.of("AA:BB:CC:DD:EE:01", "11:22:33:44:55:66"),
                device.getMacAddresses()
        );
        assertEquals("AA:BB:CC:DD:EE:01", device.getMacAddress());
    }
}
