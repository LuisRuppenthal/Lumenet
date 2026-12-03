package br.com.lumenet.log;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.NonNull;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/logs")
public class LogIngestionController {

    private final LogService logService;

    public LogIngestionController(LogService logService) {
        this.logService = logService;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LogIngestionResponse> ingest(
            @NonNull HttpServletRequest request
    ) throws IOException {
        return ResponseEntity.ok(logService.ingest(
                request.getInputStream(),
                request.getContentLengthLong()
        ));
    }
}
