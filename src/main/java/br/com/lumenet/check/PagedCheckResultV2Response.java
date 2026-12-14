package br.com.lumenet.check;

import java.util.List;

public record PagedCheckResultV2Response(
        List<CheckResultV2Response> items,
        long total,
        Integer nextPage
) {
}
