package br.com.lumenet.log;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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
    public ResponseEntity<LogIngestionResponse> ingest(@RequestBody byte[] requestBody) {
        return ResponseEntity.ok(logService.ingest(requestBody));
    }
}
