package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import br.com.lumenet.check.CheckResultRepository;
import br.com.lumenet.check.DeviceCheckStatistics;
import br.com.lumenet.device.DeviceCidrResolver;
import br.com.lumenet.query.QueryValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardUptimeServiceTest {

    @Mock
    private CheckResultRepository checkResultRepository;

    @Mock
    private DeviceCidrResolver deviceCidrResolver;

    @Mock
    private DeviceCheckStatistics deviceWithResults;

    @Mock
    private DeviceCheckStatistics deviceWithoutResults;

    @Test
    void calculatesSuccessPercentageAndReturnsNullWithoutChecks() {
        Instant from = Instant.parse("2026-01-01T00:00:00Z");
        Instant to = Instant.parse("2026-01-02T00:00:00Z");
        UUID deviceWithResultsId = UUID.randomUUID();
        UUID deviceWithoutResultsId = UUID.randomUUID();
        when(deviceWithResults.getDeviceId()).thenReturn(deviceWithResultsId);
        when(deviceWithResults.getDeviceName()).thenReturn("Alpha");
        when(deviceWithResults.getDeviceHost()).thenReturn("192.0.2.10");
        when(deviceWithResults.getTotalChecks()).thenReturn(4L);
        when(deviceWithResults.getSuccessfulChecks()).thenReturn(3L);
        when(deviceWithoutResults.getDeviceId()).thenReturn(deviceWithoutResultsId);
        when(deviceWithoutResults.getDeviceName()).thenReturn("Beta");
        when(deviceWithoutResults.getDeviceHost()).thenReturn("198.51.100.10");
        when(deviceWithoutResults.getTotalChecks()).thenReturn(0L);
        when(checkResultRepository.findAvailabilityBetween(from, to))
                .thenReturn(List.of(deviceWithResults, deviceWithoutResults));
        when(deviceCidrResolver.resolveCidrs(
                List.of("192.0.2.10", "198.51.100.10")
        )).thenReturn(java.util.Map.of("192.0.2.10", "192.0.2.0/24"));

        List<DeviceAvailabilityResponse> response =
                new DashboardUptimeService(
                        checkResultRepository,
                        deviceCidrResolver
                ).availability(from, to);

        assertEquals(2, response.size());
        assertEquals(deviceWithResultsId, response.getFirst().deviceId());
        assertEquals("Alpha", response.getFirst().deviceName());
        assertEquals("192.0.2.0/24", response.getFirst().cidr());
        assertEquals(75.0, response.getFirst().availabilityPercent());
        assertEquals(deviceWithoutResultsId, response.get(1).deviceId());
        assertEquals("Beta", response.get(1).deviceName());
        assertNull(response.get(1).availabilityPercent());
        verify(checkResultRepository).findAvailabilityBetween(from, to);
    }

    @Test
    void rejectsReversedPeriodBeforeQuerying() {
        DashboardUptimeService service = new DashboardUptimeService(
                checkResultRepository,
                deviceCidrResolver
        );

        assertThrows(
                QueryValidationException.class,
                () -> service.availability(
                        Instant.parse("2026-01-02T00:00:00Z"),
                        Instant.parse("2026-01-01T00:00:00Z")
                )
        );
        verifyNoInteractions(checkResultRepository);
    }
}
