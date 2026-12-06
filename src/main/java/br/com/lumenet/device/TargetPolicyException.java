package br.com.lumenet.device;

import org.springframework.http.HttpStatus;

public class TargetPolicyException extends RuntimeException {

    private final HttpStatus status;

    public TargetPolicyException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
