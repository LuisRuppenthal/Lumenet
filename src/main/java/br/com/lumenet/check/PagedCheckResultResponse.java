package br.com.lumenet.check;

import java.util.List;

public record PagedCheckResultResponse(
        List<CheckResultResponse> items,
        long total,
        Integer nextPage
) {
}
