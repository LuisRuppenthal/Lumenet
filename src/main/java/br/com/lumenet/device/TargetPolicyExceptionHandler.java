package br.com.lumenet.device;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = TargetPolicyController.class)
public class TargetPolicyExceptionHandler {

    @ExceptionHandler(TargetPolicyException.class)
    public ProblemDetail handleTargetPolicyException(TargetPolicyException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                exception.getStatus(),
                exception.getMessage()
        );
        problem.setTitle(titleFor(exception.getStatus()));
        return problem;
    }

    private String titleFor(HttpStatus status) {
        return switch (status) {
            case BAD_REQUEST -> "Dados inválidos";
            case CONFLICT -> "Conflito";
            case NOT_FOUND -> "Não encontrado";
            default -> "Erro";
        };
    }
}
