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
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Entity
@Table(name = "device")
public class Device {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 255)
    @NotBlank(message = "O nome não pode estar vazio")
    @Size(max = 255, message = "O nome deve ter no máximo 255 caracteres")
    private String name;

    @Column(nullable = false, length = 255)
    @NotBlank(message = "O endereço não pode estar vazio")
    @Size(max = 255, message = "O endereço deve ter no máximo 255 caracteres")
    private String host;

    @Column(name = "mac_address", length = 17)
    @Size(max = 17, message = "O MAC deve ter no máximo 17 caracteres")
    @Pattern(
            regexp = "^([0-9A-Fa-f]{2}([:-][0-9A-Fa-f]{2}){5})?$",
            message = "O MAC deve usar o formato AA:BB:CC:DD:EE:FF"
    )
    private String macAddress;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @NotNull(message = "O tipo é obrigatório")
    private DeviceType type;

    @Column(nullable = false)
    private boolean enabled = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "check_type", nullable = false, length = 20)
    @NotNull(message = "O tipo de verificação é obrigatório")
    private CheckType checkType;

    @Column
    @Min(value = 1, message = "A porta deve estar entre 1 e 65535")
    @Max(value = 65535, message = "A porta deve estar entre 1 e 65535")
    private Integer port;

    @Column(name = "http_path", length = 2048)
    @Size(max = 2048, message = "O caminho HTTP deve ter no máximo 2048 caracteres")
    private String httpPath;

    @Column(name = "expected_status")
    @Min(value = 100, message = "O status esperado deve estar entre 100 e 599")
    @Max(value = 599, message = "O status esperado deve estar entre 100 e 599")
    private Integer expectedStatus;

    @Column(name = "interval_seconds", nullable = false)
    @NotNull(message = "O intervalo é obrigatório")
    @Min(value = 10, message = "O intervalo deve ser de no mínimo 10 segundos")
    private Integer intervalSeconds;

    @Column(name = "timeout_ms", nullable = false)
    @NotNull(message = "O tempo limite é obrigatório")
    @Min(value = 100, message = "O tempo limite deve estar entre 100 ms e 10000 ms")
    @Max(value = 10000, message = "O tempo limite deve estar entre 100 ms e 10000 ms")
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
        this(name, host, null, type, checkType, port, httpPath,
                expectedStatus, intervalSeconds, timeoutMs);
    }

    public Device(String name, String host, String macAddress, DeviceType type,
                  CheckType checkType, Integer port, String httpPath,
                  Integer expectedStatus, Integer intervalSeconds, Integer timeoutMs) {
        this.name = name;
        this.host = host;
        this.macAddress = macAddress;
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

    public String getMacAddress() {
        return macAddress;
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

    public void recordCheckResult(boolean success) {
        consecutiveFailures = success ? 0 : Math.incrementExact(consecutiveFailures);
    }

    public Instant getCreatedAtUtc() {
        return createdAtUtc;
    }

    public boolean update(DeviceCreateRequest request) {
        boolean operationalChange =
                !java.util.Objects.equals(host, request.host())
                        || !java.util.Objects.equals(checkType, request.checkType())
                        || !java.util.Objects.equals(port, request.port())
                        || !java.util.Objects.equals(httpPath, request.httpPath())
                        || !java.util.Objects.equals(expectedStatus, request.expectedStatus())
                        || !java.util.Objects.equals(intervalSeconds, request.intervalSeconds())
                        || !java.util.Objects.equals(timeoutMs, request.timeoutMs());

        name = request.name();
        host = request.host();
        macAddress = request.macAddress();
        type = request.type();
        checkType = request.checkType();
        port = request.port();
        httpPath = request.httpPath();
        expectedStatus = request.expectedStatus();
        intervalSeconds = request.intervalSeconds();
        timeoutMs = request.timeoutMs();

        if (operationalChange) {
            consecutiveFailures = 0;
        }
        return operationalChange;
    }

    public void deactivate() {
        enabled = false;
    }
}
