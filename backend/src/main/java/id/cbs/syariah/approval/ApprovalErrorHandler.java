package id.cbs.syariah.approval;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Problem details for the approvals API. A missing reason adds an {@code errors} map of field to message. */
@RestControllerAdvice(assignableTypes = ApprovalController.class)
class ApprovalErrorHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler
    ProblemDetail notFound(ApprovalNotFoundException e, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, e.getMessage(), request);
    }

    @ExceptionHandler
    ProblemDetail notAllowed(ApprovalNotAllowedException e, WebRequest request) {
        return problem(HttpStatus.FORBIDDEN, e.getMessage(), request);
    }

    @ExceptionHandler
    ProblemDetail notPending(ApprovalNotPendingException e, WebRequest request) {
        return problem(HttpStatus.CONFLICT, e.getMessage(), request);
    }

    @ExceptionHandler
    ProblemDetail conflict(ApprovalConflictException e, WebRequest request) {
        return problem(HttpStatus.CONFLICT, e.getMessage(), request);
    }

    /** Only the fixed error code is returned; the other system's own error stays in the server log. */
    @ExceptionHandler
    ProblemDetail unavailable(ApprovalUnavailableException e, WebRequest request) {
        return problem(HttpStatus.BAD_GATEWAY,
                "Nothing was changed, and the request is still pending (" + e.errorCode() + "). Try approving it again.", request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        var problem = problem(HttpStatus.BAD_REQUEST, "Invalid decision", request);
        problem.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(problem);
    }

    private static ProblemDetail problem(HttpStatus status, String detail, WebRequest request) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        if (request instanceof ServletWebRequest servlet) {
            problem.setInstance(URI.create(servlet.getRequest().getRequestURI()));
        }
        return problem;
    }
}
