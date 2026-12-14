package br.com.lumenet.check;

import java.time.Instant;
import java.util.UUID;

import org.springframework.lang.NonNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v2/devices/{deviceId}/checks")
public class CheckHistoryV2Controller {

    private final CheckHistoryService checkHistoryService;

    public CheckHistoryV2Controller(CheckHistoryService checkHistoryService) {
        this.checkHistoryService = checkHistoryService;
    }

    @GetMapping
    public PagedCheckResultV2Response list(
            @PathVariable @NonNull UUID deviceId,
            @RequestParam Instant from,
            @RequestParam Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size
    ) {
        return checkHistoryService.listV2(deviceId, from, to, page, size);
    }
}
