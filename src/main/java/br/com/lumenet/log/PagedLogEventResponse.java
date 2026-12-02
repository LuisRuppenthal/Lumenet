package br.com.lumenet.log;

import java.util.List;

public record PagedLogEventResponse(
        List<LogEventResponse> items,
        long total,
        Integer nextPage
) {
}
