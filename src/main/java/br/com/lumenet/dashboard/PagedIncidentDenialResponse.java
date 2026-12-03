package br.com.lumenet.dashboard;

import java.util.List;

public record PagedIncidentDenialResponse(
        List<IncidentDenialResponse> items,
        long total,
        Integer nextPage
) {
}
