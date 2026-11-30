package br.com.lumenet.check;

import java.time.Instant;
import java.util.UUID;

import br.com.lumenet.device.Device;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "check_result")
public class CheckResult {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "device_id", nullable = false)
    private Device device;

    @Column(name = "checked_at_utc", nullable = false)
    private Instant checkedAtUtc;

    @Column(nullable = false)
    private boolean success;

    @Column(name = "latency_ms", nullable = false)
    private long latencyMs;

    @Column(name = "error_message", length = 2048)
    private String errorMessage;

    protected CheckResult() {
    }

    public CheckResult(
            Device device,
            Instant checkedAtUtc,
            boolean success,
            long latencyMs,
            String errorMessage
    ) {
        this.device = device;
        this.checkedAtUtc = checkedAtUtc;
        this.success = success;
        this.latencyMs = latencyMs;
        this.errorMessage = errorMessage;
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

    public Instant getCheckedAtUtc() {
        return checkedAtUtc;
    }

    public boolean isSuccess() {
        return success;
    }

    public long getLatencyMs() {
        return latencyMs;
    }

    public String getErrorMessage() {
        return errorMessage;
    }
}
