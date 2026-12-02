package br.com.lumenet.log;

import org.springframework.http.HttpStatus;

public class LogIngestionException extends RuntimeException {

    private final HttpStatus status;

    public LogIngestionException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
