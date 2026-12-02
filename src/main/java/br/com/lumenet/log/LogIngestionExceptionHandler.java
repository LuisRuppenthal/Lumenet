package br.com.lumenet.log;

import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = LogIngestionController.class)
public class LogIngestionExceptionHandler {

    @ExceptionHandler(LogIngestionException.class)
    public ProblemDetail handleIngestion(LogIngestionException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                exception.getStatus(),
                exception.getMessage()
        );
        problem.setTitle(exception.getStatus().is4xxClientError()
                ? "Dados inválidos"
                : "Erro na requisição");
        return problem;
    }
}
