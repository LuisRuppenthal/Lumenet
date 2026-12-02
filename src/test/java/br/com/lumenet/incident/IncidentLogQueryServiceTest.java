package br.com.lumenet.incident;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.lumenet.device.CheckType;
import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceType;
import br.com.lumenet.log.LogEvent;
import br.com.lumenet.log.LogEventRepository;
import br.com.lumenet.query.QueryValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IncidentLogQueryServiceTest {

    @Mock
    private IncidentRepository incidentRepository;

    @Mock
    private LogEventRepository logEventRepository;

    @Test
    void queriesInclusiveIncidentWindowInReverseChronologicalPages() {
        Instant openedAt = Instant.parse("2026-01-01T12:00:00Z");
        Instant closedAt = openedAt.plusSeconds(5 * 60);
        UUID incidentId = Objects.requireNonNull(
                UUID.fromString("6a7d2c93-f7e7-49bf-8f4c-a940dbe2c26c")
        );
        Incident incident = new Incident(
                new Device(
                        "Router",
                        "192.0.2.10",
                        DeviceType.ROUTER,
                        CheckType.TCP,
                        443,
                        null,
                        null,
                        10,
                        1000
                ),
                openedAt
        );
        incident.close(closedAt);
        when(incidentRepository.findById(incidentId)).thenReturn(Optional.of(incident));
        when(logEventRepository.findByEventTimeUtcBetween(
                openedAt.minusSeconds(10 * 60),
                closedAt.plusSeconds(10 * 60),
                PageRequest.of(
                        1,
                        20,
                        Sort.by(
                                Sort.Order.desc("eventTimeUtc"),
                                Sort.Order.desc("id")
                        )
                )
        )).thenReturn(new PageImpl<>(Objects.requireNonNull(List.<LogEvent>of())));

        IncidentLogQueryService service = new IncidentLogQueryService(
                incidentRepository,
                logEventRepository
        );

        service.list(incidentId, 10, 1, 20);

        verify(incidentRepository).findById(incidentId);
        verify(logEventRepository).findByEventTimeUtcBetween(
                openedAt.minusSeconds(10 * 60),
                closedAt.plusSeconds(10 * 60),
                PageRequest.of(
                        1,
                        20,
                        Sort.by(
                                Sort.Order.desc("eventTimeUtc"),
                                Sort.Order.desc("id")
                        )
                )
        );
    }

    @Test
    void rejectsWindowAboveSixtyBeforeAccessingRepositories() {
        IncidentLogQueryService service = new IncidentLogQueryService(
                incidentRepository,
                logEventRepository
        );

        assertThrows(
                QueryValidationException.class,
                () -> service.list(
                        Objects.requireNonNull(UUID.randomUUID()),
                        61,
                        0,
                        100
                )
        );
        verifyNoInteractions(incidentRepository, logEventRepository);
    }
}
