package id.cbs.syariah.ledger;

import java.net.URI;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Problem details for the journal inquiry API. Malformed and out-of-range parameters are handled by
 * the base class as 400 problem details; filter rules add an {@code errors} map of field to message.
 */
@RestControllerAdvice(assignableTypes = JournalController.class)
class JournalErrorHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler
    ProblemDetail invalid(InvalidJournalQueryException e, WebRequest request) {
        var problem = problem(HttpStatus.BAD_REQUEST, "Invalid journal query", request);
        problem.setProperty("errors", Map.copyOf(e.fieldErrors()));
        return problem;
    }

    @ExceptionHandler
    ProblemDetail notFound(JournalNotFoundException e, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, e.getMessage(), request);
    }

    private static ProblemDetail problem(HttpStatus status, String detail, WebRequest request) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        if (request instanceof ServletWebRequest servlet) {
            problem.setInstance(URI.create(servlet.getRequest().getRequestURI()));
        }
        return problem;
    }
}
