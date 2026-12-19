package br.com.lumenet.check;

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

    @Column(name = "checked_address", length = 45)
    private String checkedAddress;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Connectivity connectivity = Connectivity.UNKNOWN;

    @Enumerated(EnumType.STRING)
    @Column(name = "identity_status", nullable = false, length = 20)
    private IdentityStatus identityStatus = IdentityStatus.UNKNOWN;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private CheckOutcome outcome = CheckOutcome.INDETERMINATE;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome_reason", nullable = false, length = 40)
    private CheckReason outcomeReason = CheckReason.LEGACY;

    @Column(name = "observed_mac", length = 17)
    private String observedMac;

    @Column(name = "evidence_address", length = 45)
    private String evidenceAddress;

    @Column(name = "evidence_check_id")
    private UUID evidenceCheckId;

    @Column(name = "evidence_at_utc")
    private Instant evidenceAtUtc;

    @Column(name = "evidence_age_ms")
    private Long evidenceAgeMs;

    @Column(name = "evidence_valid")
    private Boolean evidenceValid;

    @Column(name = "evidence_source", length = 100)
    private String evidenceSource;

    @Column(name = "evidence_interface", length = 100)
    private String evidenceInterface;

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

    static CheckResult fromCheck(
            Device device,
            Instant checkedAtUtc,
            TcpCheckOutcome protocol,
            IdentityAssessment assessment
    ) {
        CheckResult result = new CheckResult(
                device, checkedAtUtc, protocol.success(), protocol.latencyMs(),
                protocol.errorMessage()
        );
        result.checkedAddress = protocol.checkedAddress();
        result.connectivity = protocol.attempted()
                ? (protocol.success() ? Connectivity.SUCCESS : Connectivity.FAILURE)
                : Connectivity.NOT_CHECKED;
        result.applyIdentityAssessment(assessment);
        if (!protocol.attempted()) {
            result.identityStatus = IdentityStatus.UNKNOWN;
            result.outcomeReason = CheckReason.TARGET_REJECTED;
            result.outcome = CheckOutcome.INDETERMINATE;
        } else if (result.identityStatus == IdentityStatus.CONFIRMED) {
            result.outcome = protocol.success()
                    ? CheckOutcome.CONFIRMED_SUCCESS : CheckOutcome.CONFIRMED_FAILURE;
            result.outcomeReason = protocol.success()
                    ? CheckReason.IDENTITY_CONFIRMED : CheckReason.PROTOCOL_FAILURE;
        }
        return result;
    }

    void applyIdentityAssessment(IdentityAssessment assessment) {
        identityStatus = assessment.status();
        outcomeReason = assessment.reason();
        outcome = CheckOutcome.INDETERMINATE;
        if (connectivity == Connectivity.NOT_CHECKED) {
            identityStatus = IdentityStatus.UNKNOWN;
            outcomeReason = CheckReason.TARGET_REJECTED;
        } else if (identityStatus == IdentityStatus.CONFIRMED) {
            outcome = connectivity == Connectivity.SUCCESS
                    ? CheckOutcome.CONFIRMED_SUCCESS : CheckOutcome.CONFIRMED_FAILURE;
            outcomeReason = connectivity == Connectivity.SUCCESS
                    ? CheckReason.IDENTITY_CONFIRMED : CheckReason.PROTOCOL_FAILURE;
        }
        IdentityEvidence evidence = assessment.evidence();
        if (evidence != null) {
            observedMac = evidence.macAddress();
            evidenceAddress = evidence.address();
            evidenceCheckId = evidence.checkId();
            evidenceAtUtc = evidence.observedAtUtc();
            evidenceAgeMs = evidence.ageMeasuredByServer().toMillis();
            evidenceValid = assessment.evidenceValid();
            evidenceSource = evidence.source();
            evidenceInterface = evidence.networkInterface();
        } else {
            observedMac = null;
            evidenceAddress = null;
            evidenceCheckId = null;
            evidenceAtUtc = null;
            evidenceAgeMs = null;
            evidenceValid = null;
            evidenceSource = null;
            evidenceInterface = null;
        }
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

    public String getCheckedAddress() {
        return checkedAddress;
    }

    public Connectivity getConnectivity() {
        return connectivity;
    }

    public IdentityStatus getIdentityStatus() {
        return identityStatus;
    }

    public CheckOutcome getOutcome() {
        return outcome;
    }

    public CheckReason getOutcomeReason() {
        return outcomeReason;
    }

    public String getObservedMac() {
        return observedMac;
    }

    public String getEvidenceAddress() {
        return evidenceAddress;
    }

    public UUID getEvidenceCheckId() {
        return evidenceCheckId;
    }

    public Instant getEvidenceAtUtc() {
        return evidenceAtUtc;
    }

    public Long getEvidenceAgeMs() {
        return evidenceAgeMs;
    }

    public Boolean getEvidenceValid() {
        return evidenceValid;
    }

    public String getEvidenceSource() {
        return evidenceSource;
    }

    public String getEvidenceInterface() {
        return evidenceInterface;
    }
}
