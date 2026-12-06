package br.com.lumenet.device;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class DeviceExceptionHandler {

    @ExceptionHandler(DeviceValidationException.class)
    public ProblemDetail handleValidation(DeviceValidationException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "Um ou mais campos do dispositivo são inválidos"
        );
        problem.setTitle("Dados inválidos");
        problem.setProperties(Map.of(
                "invalidFields", exception.getResult().getInvalidFields(),
                "fieldErrors", exception.getResult().getFieldErrors()
        ));
        return problem;
    }

    @ExceptionHandler(DuplicateDeviceNameException.class)
    public ProblemDetail handleDuplicate(DuplicateDeviceNameException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                exception.getMessage()
        );
        problem.setTitle("Conflito");
        return problem;
    }

    @ExceptionHandler(DeviceNotFoundException.class)
    public ProblemDetail handleNotFound(DeviceNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND,
                exception.getMessage()
        );
        problem.setTitle("Não encontrado");
        return problem;
    }

    @ExceptionHandler(DevicePaginationException.class)
    public ProblemDetail handlePagination(DevicePaginationException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                exception.getMessage()
        );
        problem.setTitle("Dados inválidos");
        return problem;
    }

    @ExceptionHandler(DeviceDiscoveryException.class)
    public ProblemDetail handleDiscovery(DeviceDiscoveryException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                exception.getMessage()
        );
        problem.setTitle("Dados inválidos");
        return problem;
    }

    @ExceptionHandler(DeviceDiscoveryInProgressException.class)
    public ProblemDetail handleDiscoveryInProgress(
            DeviceDiscoveryInProgressException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                exception.getMessage()
        );
        problem.setTitle("Conflito");
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadableRequest(HttpMessageNotReadableException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "O corpo da requisição é inválido"
        );
        problem.setTitle("Dados inválidos");
        problem.setProperties(Map.of("invalidFields", List.of()));
        return problem;
    }
}
