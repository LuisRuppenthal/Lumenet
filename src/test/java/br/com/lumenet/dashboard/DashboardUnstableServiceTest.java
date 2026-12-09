package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import br.com.lumenet.incident.DeviceIncidentStatistics;
import br.com.lumenet.incident.IncidentRepository;
import br.com.lumenet.device.DeviceCidrResolver;
import br.com.lumenet.query.QueryValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardUnstableServiceTest {

    @Mock
    private IncidentRepository incidentRepository;

    @Mock
    private DeviceCidrResolver deviceCidrResolver;

    @Mock
    private DeviceIncidentStatistics firstDevice;

    @Mock
    private DeviceIncidentStatistics secondDevice;

    @Test
    void returnsRepositoryRankingForRequestedPeriodAndLimitsResultsToFive() {
        Instant from = Instant.parse("2026-01-01T00:00:00Z");
        Instant to = Instant.parse("2026-01-31T23:59:59Z");
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        when(firstDevice.getDeviceId()).thenReturn(firstId);
        when(firstDevice.getDeviceName()).thenReturn("Alpha");
        when(firstDevice.getDeviceHost()).thenReturn("192.0.2.10");
        when(firstDevice.getIncidentCount()).thenReturn(3L);
        when(secondDevice.getDeviceId()).thenReturn(secondId);
        when(secondDevice.getDeviceName()).thenReturn("Beta");
        when(secondDevice.getDeviceHost()).thenReturn("198.51.100.10");
        when(secondDevice.getIncidentCount()).thenReturn(2L);
        when(incidentRepository.findMostUnstableBetween(from, to, PageRequest.of(0, 5)))
                .thenReturn(List.of(firstDevice, secondDevice));
        when(deviceCidrResolver.resolveCidrs(
                List.of("192.0.2.10", "198.51.100.10")
        )).thenReturn(java.util.Map.of("192.0.2.10", "192.0.2.0/24"));

        List<DeviceInstabilityResponse> response =
                new DashboardUnstableService(
                        incidentRepository,
                        deviceCidrResolver
                ).mostUnstable(from, to);

        assertEquals(2, response.size());
        assertEquals(new DeviceInstabilityResponse(
                firstId,
                "Alpha",
                "192.0.2.0/24",
                3L
        ), response.get(0));
        assertEquals(new DeviceInstabilityResponse(
                secondId,
                "Beta",
                null,
                2L
        ), response.get(1));
        verify(incidentRepository).findMostUnstableBetween(from, to, PageRequest.of(0, 5));
    }

    @Test
    void rejectsReversedPeriodBeforeQuerying() {
        DashboardUnstableService service = new DashboardUnstableService(
                incidentRepository,
                deviceCidrResolver
        );

        assertThrows(
                QueryValidationException.class,
                () -> service.mostUnstable(
                        Instant.parse("2026-01-02T00:00:00Z"),
                        Instant.parse("2026-01-01T00:00:00Z")
                )
        );
        verifyNoInteractions(incidentRepository);
    }
}
