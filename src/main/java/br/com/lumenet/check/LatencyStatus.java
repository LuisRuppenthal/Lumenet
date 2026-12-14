package br.com.lumenet.check;

import java.time.Duration;
import java.time.Instant;

import br.com.lumenet.device.LatencyThresholds;

public enum LatencyStatus {
    DARK_GREEN, GREEN, YELLOW, ORANGE, RED, GRAY;

    static LatencyStatus forResult(CheckResult result, Instant now) {
        if (!isRecent(result, now)
                || result.getIdentityStatus() != IdentityStatus.CONFIRMED) {
            return GRAY;
        }
        if (result.getOutcome() == CheckOutcome.CONFIRMED_FAILURE) {
            return RED;
        }
        if (result.getOutcome() != CheckOutcome.CONFIRMED_SUCCESS
                || result.getLatencyMs() < 0) {
            return GRAY;
        }
        LatencyThresholds thresholds = result.getDevice().getLatencyThresholds();
        long latency = result.getLatencyMs();
        if (latency < thresholds.darkGreen()) return DARK_GREEN;
        if (latency < thresholds.green()) return GREEN;
        if (latency < thresholds.yellow()) return YELLOW;
        if (latency < thresholds.orange()) return ORANGE;
        return RED;
    }

    static boolean isRecent(CheckResult result, Instant now) {
        Instant checkedAt = result.getCheckedAtUtc();
        return checkedAt != null && !checkedAt.isBefore(now.minus(Duration.ofHours(24)))
                && !checkedAt.isAfter(now);
    }
}
