package br.com.lumenet.check;

import java.time.Instant;
import java.util.UUID;

public record CheckResultResponse(
        UUID id,
        UUID deviceId,
        Instant checkedAtUtc,
        Boolean success,
        long latencyMs,
        String errorMessage
) {

    public static CheckResultResponse from(CheckResult result) {
        return new CheckResultResponse(
                result.getId(),
                result.getDeviceId(),
                result.getCheckedAtUtc(),
                switch (result.getOutcome()) {
                    case CONFIRMED_SUCCESS -> Boolean.TRUE;
                    case CONFIRMED_FAILURE -> Boolean.FALSE;
                    case INDETERMINATE -> null;
                },
                result.getLatencyMs(),
                result.getErrorMessage()
        );
    }
}
