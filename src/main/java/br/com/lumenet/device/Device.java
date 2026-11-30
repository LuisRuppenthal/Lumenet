package br.com.lumenet.device;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Table(name = "device")
public class Device {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 255)
    private String name;

    @Column(nullable = false, length = 255)
    private String host;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DeviceType type;

    @Column(nullable = false)
    private boolean enabled = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "check_type", nullable = false, length = 20)
    private CheckType checkType;

    @Column(nullable = false)
    private Integer port;

    @Column(name = "http_path", length = 2048)
    private String httpPath;

    @Column(name = "expected_status")
    private Integer expectedStatus;

    @Column(name = "interval_seconds", nullable = false)
    private Integer intervalSeconds;

    @Column(name = "timeout_ms", nullable = false)
    private Integer timeoutMs;

    @Column(name = "consecutive_failures", nullable = false)
    private Integer consecutiveFailures = 0;

    @Column(name = "created_at_utc", nullable = false)
    private Instant createdAtUtc;

    protected Device() {
    }

    public Device(String name, String host, DeviceType type, CheckType checkType,
                  Integer port, String httpPath, Integer expectedStatus,
                  Integer intervalSeconds, Integer timeoutMs) {
        this.name = name;
        this.host = host;
        this.type = type;
        this.enabled = true;
        this.checkType = checkType;
        this.port = port;
        this.httpPath = httpPath;
        this.expectedStatus = expectedStatus;
        this.intervalSeconds = intervalSeconds;
        this.timeoutMs = timeoutMs;
        this.consecutiveFailures = 0;
    }

    @PrePersist
    void initializeDefaults() {
        if (createdAtUtc == null) {
            createdAtUtc = Instant.now();
        }
        if (consecutiveFailures == null) {
            consecutiveFailures = 0;
        }
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getHost() {
        return host;
    }

    public DeviceType getType() {
        return type;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public CheckType getCheckType() {
        return checkType;
    }

    public Integer getPort() {
        return port;
    }

    public String getHttpPath() {
        return httpPath;
    }

    public Integer getExpectedStatus() {
        return expectedStatus;
    }

    public Integer getIntervalSeconds() {
        return intervalSeconds;
    }

    public Integer getTimeoutMs() {
        return timeoutMs;
    }

    public Integer getConsecutiveFailures() {
        return consecutiveFailures;
    }

    public Instant getCreatedAtUtc() {
        return createdAtUtc;
    }
}
