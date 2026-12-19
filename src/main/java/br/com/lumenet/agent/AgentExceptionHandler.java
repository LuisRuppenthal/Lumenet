package br.com.lumenet.agent;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {
        AgentChannelController.class, AgentCommandController.class, AgentScanCommandController.class
})
class AgentExceptionHandler {

    @ExceptionHandler({AgentValidationException.class, MethodArgumentNotValidException.class})
    ProblemDetail validation() {
        return problem(HttpStatus.BAD_REQUEST, "Dados inválidos", "Os dados do agente são inválidos");
    }

    @ExceptionHandler(AgentSecurityException.class)
    ProblemDetail authorization() {
        return problem(HttpStatus.UNAUTHORIZED, "Não autorizado",
                "Agente, código ou credencial inválida, expirada ou não autorizada");
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
