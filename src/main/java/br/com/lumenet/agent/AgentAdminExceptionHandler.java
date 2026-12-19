package br.com.lumenet.agent;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = {AgentAdminController.class, AgentAdminScanController.class})
class AgentAdminExceptionHandler {
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail invalidParameter() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Identificador do agente inválido");
        problem.setTitle("Dados inválidos");
        return problem;
    }

    @ExceptionHandler(AgentAccessDeniedException.class)
    ProblemDetail accessDenied(AgentAccessDeniedException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, exception.getMessage());
        problem.setTitle("Acesso negado");
        return problem;
    }

    @ExceptionHandler(AgentSecurityException.class)
    ProblemDetail notFound() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,
                "Agente desconhecido ou indisponível");
        problem.setTitle("Não encontrado");
        return problem;
    }
}
