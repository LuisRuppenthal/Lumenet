package br.com.lumenet.query;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import br.com.lumenet.check.CheckHistoryController;
import br.com.lumenet.dashboard.DashboardUnstableController;
import br.com.lumenet.dashboard.DashboardUptimeController;
import br.com.lumenet.incident.IncidentController;
import br.com.lumenet.incident.IncidentNotFoundException;
import br.com.lumenet.log.LogQueryController;

@RestControllerAdvice(assignableTypes = {
        CheckHistoryController.class,
        DashboardUnstableController.class,
        DashboardUptimeController.class,
        IncidentController.class,
        LogQueryController.class
})
public class QueryExceptionHandler {

    @ExceptionHandler(QueryValidationException.class)
    public ProblemDetail handleQueryValidation(QueryValidationException exception) {
        return badRequest(exception.getMessage());
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ProblemDetail handleMissingParameter(
            MissingServletRequestParameterException exception
    ) {
        return badRequest("O parâmetro '" + exception.getParameterName() + "' é obrigatório");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleInvalidParameter(MethodArgumentTypeMismatchException exception) {
        return badRequest("O parâmetro '" + exception.getName() + "' é inválido");
    }

    @ExceptionHandler(IncidentNotFoundException.class)
    public ProblemDetail handleIncidentNotFound(IncidentNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND,
                exception.getMessage()
        );
        problem.setTitle("Incidente não encontrado");
        return problem;
    }

    private ProblemDetail badRequest(String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                detail
        );
        problem.setTitle("Dados inválidos");
        return problem;
    }
}
