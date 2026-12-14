package br.com.lumenet.incident;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import br.com.lumenet.check.CheckOutcome;
import br.com.lumenet.device.CheckType;
import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceRepository;
import br.com.lumenet.device.DeviceType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IncidentServiceTest {

    private static final UUID DEVICE_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Mock
    private DeviceRepository deviceRepository;

    @Mock
    private IncidentRepository incidentRepository;

    private Device device;
    private IncidentService incidentService;

    @BeforeEach
    void setUp() {
        device = new Device(
                "Test device",
                "192.0.2.1",
                DeviceType.SERVER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );
        when(deviceRepository.findByIdForUpdate(DEVICE_ID))
                .thenReturn(Optional.of(device));
        incidentService = new IncidentService(
                deviceRepository,
                incidentRepository,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @SuppressWarnings("null")
    @Test
    void opensAnIncidentOnlyAfterThreeConsecutiveFailures() {
        when(incidentRepository.findFirstByDevice_IdAndStatusOrderByOpenedAtUtcDesc(
                DEVICE_ID, IncidentStatus.OPEN
        )).thenReturn(Optional.empty());

        incidentService.processCheckOutcome(DEVICE_ID, CheckOutcome.CONFIRMED_FAILURE);
        incidentService.processCheckOutcome(DEVICE_ID, CheckOutcome.CONFIRMED_FAILURE);

        assertEquals(2, device.getConsecutiveFailures());
        verify(incidentRepository, never()).save(
                org.mockito.ArgumentMatchers.any(Incident.class));

        incidentService.processCheckOutcome(DEVICE_ID, CheckOutcome.CONFIRMED_FAILURE);

        assertEquals(3, device.getConsecutiveFailures());
        org.mockito.ArgumentCaptor<Incident> incident =
                org.mockito.ArgumentCaptor.forClass(Incident.class);
        verify(incidentRepository).save(incident.capture());
        assertEquals(IncidentStatus.OPEN, incident.getValue().getStatus());
        assertEquals(NOW, incident.getValue().getOpenedAtUtc());
    }

    @Test
    void closesOpenIncidentOnFirstSuccessfulCheckAndResetsFailureCount() {
        device.recordCheckResult(false);
        device.recordCheckResult(false);
        Incident incident = new Incident(device, NOW.minusSeconds(30));
        when(incidentRepository.findFirstByDevice_IdAndStatusOrderByOpenedAtUtcDesc(
                DEVICE_ID, IncidentStatus.OPEN
        )).thenReturn(Optional.of(incident));

        incidentService.processCheckOutcome(DEVICE_ID, CheckOutcome.CONFIRMED_SUCCESS);

        assertEquals(0, device.getConsecutiveFailures());
        assertEquals(IncidentStatus.CLOSED, incident.getStatus());
        assertEquals(NOW, incident.getClosedAtUtc());
        verify(incidentRepository).save(incident);
    }

    @Test
    void closesOpenIncidentWhenDeviceIsDeactivated() {
        Incident incident = new Incident(device, NOW.minusSeconds(30));
        when(incidentRepository.findFirstByDevice_IdAndStatusOrderByOpenedAtUtcDesc(
                DEVICE_ID, IncidentStatus.OPEN
        )).thenReturn(Optional.of(incident));

        incidentService.closeOpenIncident(DEVICE_ID);

        assertEquals(IncidentStatus.CLOSED, incident.getStatus());
        assertEquals(NOW, incident.getClosedAtUtc());
    }

    @SuppressWarnings("null")
    @Test
    void leavesNoIncidentWhenDeviceHasFewerThanThreeFailures() {
        incidentService.processCheckOutcome(DEVICE_ID, CheckOutcome.CONFIRMED_FAILURE);

        assertEquals(1, device.getConsecutiveFailures());
        verify(incidentRepository, never()).save(
                org.mockito.ArgumentMatchers.any(Incident.class));
    }

    @Test
    void indeterminateInterruptsFailuresWithoutClosingOrOpeningIncident() {
        Incident incident = new Incident(device, NOW.minusSeconds(30));
        device.recordCheckResult(false);
        device.recordCheckResult(false);

        incidentService.processCheckOutcome(DEVICE_ID, CheckOutcome.INDETERMINATE);

        assertEquals(0, device.getConsecutiveFailures());
        assertEquals(IncidentStatus.OPEN, incident.getStatus());
        verify(incidentRepository, never()).findFirstByDevice_IdAndStatusOrderByOpenedAtUtcDesc(
                DEVICE_ID, IncidentStatus.OPEN
        );
        verify(incidentRepository, never()).save(
                org.mockito.ArgumentMatchers.any(Incident.class)
        );
    }

    @Test
    void failuresBeforeIndeterminateDoNotContributeToTheNextIncident() {
        device.recordCheckResult(false);
        device.recordCheckResult(false);
        incidentService.processCheckOutcome(DEVICE_ID, CheckOutcome.INDETERMINATE);
        incidentService.processCheckOutcome(DEVICE_ID, CheckOutcome.CONFIRMED_FAILURE);
        incidentService.processCheckOutcome(DEVICE_ID, CheckOutcome.CONFIRMED_FAILURE);
        assertEquals(2, device.getConsecutiveFailures());
        verify(incidentRepository, never()).save(
                org.mockito.ArgumentMatchers.any(Incident.class)
        );
        when(incidentRepository.findFirstByDevice_IdAndStatusOrderByOpenedAtUtcDesc(
                DEVICE_ID, IncidentStatus.OPEN
        )).thenReturn(Optional.empty());
        incidentService.processCheckOutcome(DEVICE_ID, CheckOutcome.CONFIRMED_FAILURE);
        verify(incidentRepository).save(org.mockito.ArgumentMatchers.any(Incident.class));
    }
}
