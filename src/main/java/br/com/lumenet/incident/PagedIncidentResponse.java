package br.com.lumenet.incident;

import java.util.List;

public record PagedIncidentResponse(
        List<IncidentResponse> items,
        long total,
        Integer nextPage
) {
}
