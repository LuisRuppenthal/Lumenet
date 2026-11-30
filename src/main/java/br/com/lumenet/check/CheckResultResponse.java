package br.com.lumenet.check;

import java.time.Instant;
import java.util.UUID;

public record CheckResultResponse(
        UUID id,
        UUID deviceId,
        Instant checkedAtUtc,
        boolean success,
        long latencyMs,
        String errorMessage
) {

    public static CheckResultResponse from(CheckResult result) {
        return new CheckResultResponse(
                result.getId(),
                result.getDeviceId(),
                result.getCheckedAtUtc(),
                result.isSuccess(),
                result.getLatencyMs(),
                result.getErrorMessage()
        );
    }
}
