package br.com.lumenet.device;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Entity
@Table(name = "device")
public class Device {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 255)
    @NotBlank(message = "O nome não pode estar vazio")
    @Size(max = 255, message = "O nome deve ter no máximo 255 caracteres")
    private String name;

    @Column(nullable = false, length = 255)
    @NotBlank(message = "O endereço não pode estar vazio")
    @Size(max = 255, message = "O endereço deve ter no máximo 255 caracteres")
    private String host;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
            name = "device_mac_address",
            joinColumns = @JoinColumn(name = "device_id")
    )
    @OrderColumn(name = "position")
    @Column(name = "mac_address", nullable = false, length = 17)
    private List<String> macAddresses = new ArrayList<>();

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

    @Column(name = "latency_dark_green_ms", nullable = false)
    private int latencyDarkGreenMs = 20;

    @Column(name = "latency_green_ms", nullable = false)
    private int latencyGreenMs = 50;

    @Column(name = "latency_yellow_ms", nullable = false)
    private int latencyYellowMs = 100;

    @Column(name = "latency_orange_ms", nullable = false)
    private int latencyOrangeMs = 200;

    @Column(name = "created_at_utc", nullable = false)
    private Instant createdAtUtc;

    protected Device() {
    }

    public Device(String name, String host, DeviceType type, CheckType checkType,
                  Integer port, String httpPath, Integer expectedStatus,
                  Integer intervalSeconds, Integer timeoutMs) {
        this(name, host, (String) null, type, checkType, port, httpPath,
                expectedStatus, intervalSeconds, timeoutMs);
    }

    public Device(String name, String host, String macAddress, DeviceType type,
                  CheckType checkType, Integer port, String httpPath,
                  Integer expectedStatus, Integer intervalSeconds, Integer timeoutMs) {
        this.name = name;
        this.host = host;
        this.macAddresses = normalizeMacAddresses(
                macAddress == null ? List.of() : List.of(macAddress)
        );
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

    public static Device withMacAddresses(
            String name,
            String host,
            Collection<String> macAddresses,
            DeviceType type,
            CheckType checkType,
            Integer port,
            String httpPath,
            Integer expectedStatus,
            Integer intervalSeconds,
            Integer timeoutMs
    ) {
        Device device = new Device(
                name,
                host,
                (String) null,
                type,
                checkType,
                port,
                httpPath,
                expectedStatus,
                intervalSeconds,
                timeoutMs
        );
        device.macAddresses = normalizeMacAddresses(macAddresses);
        return device;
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
        return macAddresses.isEmpty() ? null : macAddresses.getFirst();
    }

    public List<String> getMacAddresses() {
        return List.copyOf(macAddresses);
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

    public LatencyThresholds getLatencyThresholds() {
        return new LatencyThresholds(
                latencyDarkGreenMs, latencyGreenMs, latencyYellowMs, latencyOrangeMs);
    }

    public void setLatencyThresholds(LatencyThresholds thresholds) {
        if (thresholds == null || !thresholds.isValid()) {
            throw new DeviceValidationException(new DeviceValidationResult(java.util.Map.of(
                    "latencyThresholds",
                    List.of("Os quatro limites de latência devem ser inteiros positivos e crescentes")
            )));
        }
        latencyDarkGreenMs = thresholds.darkGreen();
        latencyGreenMs = thresholds.green();
        latencyYellowMs = thresholds.yellow();
        latencyOrangeMs = thresholds.orange();
    }

    public Integer getConsecutiveFailures() {
        return consecutiveFailures;
    }

    public void recordCheckResult(boolean success) {
        consecutiveFailures = success ? 0 : Math.incrementExact(consecutiveFailures);
    }

    public void resetConsecutiveFailures() {
        consecutiveFailures = 0;
    }

    public Instant getCreatedAtUtc() {
        return createdAtUtc;
    }

    public boolean update(DeviceCreateRequest request) {
        boolean operationalChange =
                !Objects.equals(host, request.host())
                        || !Objects.equals(checkType, request.checkType())
                        || !Objects.equals(port, request.port())
                        || !Objects.equals(httpPath, request.httpPath())
                        || !Objects.equals(expectedStatus, request.expectedStatus())
                        || !Objects.equals(intervalSeconds, request.intervalSeconds())
                        || !Objects.equals(timeoutMs, request.timeoutMs());

        name = request.name();
        host = request.host();
        macAddresses = normalizeMacAddresses(request.allMacAddresses());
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

    public void updateHostAutomatically(String newHost) {
        host = newHost;
    }

    static String normalizeMacAddress(String macAddress) {
        return macAddress.trim().replace('-', ':').toUpperCase(Locale.ROOT);
    }

    private static List<String> normalizeMacAddresses(Collection<String> addresses) {
        Set<String> normalized = new LinkedHashSet<>();
        if (addresses != null) {
            for (String address : addresses) {
                if (address != null && !address.isBlank()) {
                    normalized.add(normalizeMacAddress(address));
                }
            }
        }
        return new ArrayList<>(normalized);
    }

    public void deactivate() {
        enabled = false;
    }
}
