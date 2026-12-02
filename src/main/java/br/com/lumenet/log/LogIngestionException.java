package br.com.lumenet.log;

import org.springframework.http.HttpStatus;
import org.springframework.lang.NonNull;

public class LogIngestionException extends RuntimeException {

    @NonNull
    private final HttpStatus status;

    public LogIngestionException(@NonNull HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public @NonNull HttpStatus getStatus() {
        return status;
    }
}
