package br.com.lumenet.check;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

record IdentityAssessment(
        IdentityStatus status,
        CheckReason reason,
        IdentityEvidence evidence,
        Boolean evidenceValid
) {
    private static final Duration MAX_AGE = Duration.ofSeconds(30);

    static IdentityAssessment assess(
            List<String> expectedMacs,
            UUID checkId,
            String checkedAddress,
            Instant evaluatedAt,
            IdentityEvidence evidence
    ) {
        boolean noRegisteredMac = expectedMacs.isEmpty();
        if (evidence == null || checkId == null || checkedAddress == null
                || !checkId.equals(evidence.checkId())
                || !checkedAddress.equals(evidence.address())
                || evidence.networkInterface() == null || evidence.networkInterface().isBlank()
                || evidence.source() == null || evidence.source().isBlank()
                || evidence.observedAtUtc() == null
                || evidence.ageMeasuredByServer() == null
                || evidence.macAddress() == null
                || !evidence.macAddress().matches("(?i)[0-9a-f]{2}([:-][0-9a-f]{2}){5}")) {
            return new IdentityAssessment(
                    IdentityStatus.UNKNOWN,
                    noRegisteredMac ? CheckReason.NO_REGISTERED_MAC
                            : CheckReason.EVIDENCE_UNAVAILABLE,
                    null, null
            );
        }
        Duration age = evidence.ageMeasuredByServer();
        if (age.isNegative() || age.compareTo(MAX_AGE) > 0
                || evidence.observedAtUtc().isAfter(evaluatedAt)
                || evidence.observedAtUtc().isBefore(evaluatedAt.minus(MAX_AGE))) {
            return new IdentityAssessment(
                    IdentityStatus.UNKNOWN,
                    noRegisteredMac ? CheckReason.NO_REGISTERED_MAC : CheckReason.EVIDENCE_EXPIRED,
                    evidence, false
            );
        }
        if (noRegisteredMac) {
            return new IdentityAssessment(
                    IdentityStatus.UNKNOWN, CheckReason.NO_REGISTERED_MAC, evidence, true
            );
        }
        String observed = normalize(evidence.macAddress());
        boolean matches = expectedMacs.stream().map(IdentityAssessment::normalize)
                .anyMatch(observed::equals);
        return new IdentityAssessment(
                matches ? IdentityStatus.CONFIRMED : IdentityStatus.MISMATCH,
                matches ? CheckReason.IDENTITY_CONFIRMED : CheckReason.MAC_MISMATCH,
                evidence,
                true
        );
    }

    private static String normalize(String mac) {
        return mac.replace('-', ':').toUpperCase(Locale.ROOT);
    }
}
