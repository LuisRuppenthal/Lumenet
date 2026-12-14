package br.com.lumenet.check;

import java.time.Instant;
import java.util.UUID;

public record CheckResultV2Response(
        UUID id,
        UUID deviceId,
        Instant checkedAtUtc,
        Connectivity connectivity,
        IdentityStatus identity,
        CheckOutcome result,
        CheckReason reason,
        String reasonDescription,
        long latencyMs,
        LatencyStatus latencyStatus,
        String latencyStatusDescription,
        String errorMessage,
        Boolean legacySuccess,
        Evidence evidence
) {
    public record Evidence(
            String macAddress,
            String address,
            UUID checkId,
            Instant observedAtUtc,
            Long ageMsAtEvaluation,
            Boolean valid,
            String source,
            String networkInterface
    ) {
    }

    static CheckResultV2Response from(CheckResult result) {
        Instant now = Instant.now();
        LatencyStatus status = LatencyStatus.forResult(result, now);
        Evidence evidence = result.getEvidenceAtUtc() == null ? null : new Evidence(
                result.getObservedMac(),
                result.getEvidenceAddress(),
                result.getEvidenceCheckId(),
                result.getEvidenceAtUtc(),
                result.getEvidenceAgeMs(),
                result.getEvidenceValid(),
                result.getEvidenceSource(),
                result.getEvidenceInterface()
        );
        return new CheckResultV2Response(
                result.getId(),
                result.getDeviceId(),
                result.getCheckedAtUtc(),
                result.getConnectivity(),
                result.getIdentityStatus(),
                result.getOutcome(),
                result.getOutcomeReason(),
                result.getOutcomeReason().description(),
                result.getLatencyMs(),
                status,
                !LatencyStatus.isRecent(result, now) ? "sem verificações recentes"
                        : status == LatencyStatus.GRAY && result.getOutcome() == CheckOutcome.CONFIRMED_SUCCESS
                                ? "Latência indisponível" : result.getOutcomeReason().description(),
                result.getErrorMessage(),
                result.getOutcomeReason() == CheckReason.LEGACY ? result.isSuccess() : null,
                evidence
        );
    }
}
