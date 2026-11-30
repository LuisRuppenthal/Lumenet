package br.com.lumenet.incident;

import java.time.Instant;
import java.util.UUID;

import br.com.lumenet.device.Device;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "incident")
public class Incident {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "device_id", nullable = false)
    private Device device;

    @Column(name = "opened_at_utc", nullable = false)
    private Instant openedAtUtc;

    @Column(name = "closed_at_utc")
    private Instant closedAtUtc;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private IncidentStatus status;

    protected Incident() {
    }

    public Incident(Device device, Instant openedAtUtc) {
        this.device = device;
        this.openedAtUtc = openedAtUtc;
        this.status = IncidentStatus.OPEN;
    }

    public UUID getId() {
        return id;
    }

    public UUID getDeviceId() {
        return device.getId();
    }

    public Device getDevice() {
        return device;
    }

    public Instant getOpenedAtUtc() {
        return openedAtUtc;
    }

    public Instant getClosedAtUtc() {
        return closedAtUtc;
    }

    public IncidentStatus getStatus() {
        return status;
    }

    public void close(Instant closedAtUtc) {
        if (status == IncidentStatus.OPEN) {
            this.closedAtUtc = closedAtUtc;
            this.status = IncidentStatus.CLOSED;
        }
    }
}
