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

/**
 * Problem details for the approvals API, each with a fixed {@code code} by which screens choose their own
 * text. A missing reason adds an {@code errors} map of field to message.
 */
@RestControllerAdvice(assignableTypes = ApprovalController.class)
class ApprovalErrorHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler
    ProblemDetail notFound(ApprovalNotFoundException e, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, "NOT_FOUND", e.getMessage(), request);
    }

    @ExceptionHandler
    ProblemDetail notAllowed(ApprovalNotAllowedException e, WebRequest request) {
        return problem(HttpStatus.FORBIDDEN, "NOT_ALLOWED", e.getMessage(), request);
    }

    /** {@code requestStatus} is what the request became; {@code status} is the HTTP status of every problem. */
    @ExceptionHandler
    ProblemDetail notPending(ApprovalNotPendingException e, WebRequest request) {
        var problem = problem(HttpStatus.CONFLICT, "NOT_PENDING", e.getMessage(), request);
        problem.setProperty("requestStatus", e.status());
        return problem;
    }

    @ExceptionHandler
    ProblemDetail conflict(ApprovalConflictException e, WebRequest request) {
        return problem(HttpStatus.CONFLICT, e.code(), e.getMessage(), request);
    }

    /** Only the fixed error code is returned; the other system's own error stays in the server log. */
    @ExceptionHandler
    ProblemDetail unavailable(ApprovalUnavailableException e, WebRequest request) {
        return problem(HttpStatus.BAD_GATEWAY, "OTHER_SYSTEM_FAILED",
                "Nothing was changed, and the request is still pending (" + e.errorCode() + "). Try approving it again.", request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        var problem = problem(HttpStatus.BAD_REQUEST, "INVALID", "Invalid decision", request);
        problem.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(problem);
    }

    /** What Spring refuses by itself, such as an unknown choice in the address, carries a code too. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var response = super.handleExceptionInternal(e, body, headers, status, request);
        if (status.is4xxClientError() && response != null && response.getBody() instanceof ProblemDetail problem) {
            problem.setProperty("code", "INVALID");
        }
        return response;
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail, WebRequest request) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        if (request instanceof ServletWebRequest servlet) {
            problem.setInstance(URI.create(servlet.getRequest().getRequestURI()));
        }
        return problem;
    }
}
