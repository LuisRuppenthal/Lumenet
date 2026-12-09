package br.com.lumenet.dashboard;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import br.com.lumenet.incident.IncidentDenialStatistics;
import br.com.lumenet.incident.IncidentRepository;
import br.com.lumenet.device.DeviceCidrResolver;
import br.com.lumenet.query.QueryValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardIncidentDenialsServiceTest {

    @Mock
    private IncidentRepository incidentRepository;

    @Mock
    private DeviceCidrResolver deviceCidrResolver;

    @Mock
    private IncidentDenialStatistics statistics;

    @Test
    void mapsPagedIncidentDenialStatistics() {
        Instant from = Instant.parse("2026-01-01T00:00:00Z");
        Instant to = Instant.parse("2026-01-02T00:00:00Z");
        UUID incidentId = UUID.randomUUID();
        UUID deviceId = UUID.randomUUID();
        Instant openedAt = from.plusSeconds(60);
        when(statistics.getIncidentId()).thenReturn(incidentId);
        when(statistics.getDeviceId()).thenReturn(deviceId);
        when(statistics.getDeviceName()).thenReturn("Router");
        when(statistics.getDeviceHost()).thenReturn("192.0.2.10");
        when(statistics.getOpenedAtUtc()).thenReturn(openedAt);
        when(statistics.getDenialCount()).thenReturn(3L);
        when(incidentRepository.findIncidentDenialsBetween(
                from,
                to,
                PageRequest.of(0, 1)
        )).thenReturn(new PageImpl<>(List.of(statistics), PageRequest.of(0, 1), 2));
        when(deviceCidrResolver.resolveCidrs(List.of("192.0.2.10")))
                .thenReturn(java.util.Map.of("192.0.2.10", "192.0.2.0/24"));

        PagedIncidentDenialResponse response =
                new DashboardIncidentDenialsService(
                        incidentRepository,
                        deviceCidrResolver
                ).list(from, to, 0, 1);

        assertEquals(2, response.total());
        assertEquals(1, response.nextPage());
        assertEquals(new IncidentDenialResponse(
                incidentId,
                deviceId,
                "Router",
                "192.0.2.0/24",
                openedAt,
                3L
        ), response.items().getFirst());
        verify(incidentRepository).findIncidentDenialsBetween(
                from,
                to,
                PageRequest.of(0, 1)
        );
    }

    @Test
    void rejectsInvalidPeriodOrPaginationBeforeQuerying() {
        DashboardIncidentDenialsService service =
                new DashboardIncidentDenialsService(
                        incidentRepository,
                        deviceCidrResolver
                );
        Instant from = Instant.parse("2026-01-02T00:00:00Z");
        Instant to = Instant.parse("2026-01-01T00:00:00Z");

        assertThrows(QueryValidationException.class, () -> service.list(from, to, 0, 100));
        assertThrows(QueryValidationException.class, () -> service.list(to, from, -1, 100));
        assertThrows(QueryValidationException.class, () -> service.list(to, from, 0, 1001));
        verifyNoInteractions(incidentRepository);
    }
}
