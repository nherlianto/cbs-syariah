package id.cbs.syariah.eod;

import id.cbs.syariah.approval.PendingApprovalExistsException;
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

/** Problem details for the EOD API, each with a fixed {@code code} by which screens choose their own text. */
@RestControllerAdvice(assignableTypes = EodController.class)
class EodErrorHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler
    ProblemDetail conflict(EodConflictException e, WebRequest request) {
        return problem(HttpStatus.CONFLICT, e.reason().name(), e.getMessage(), request);
    }

    @ExceptionHandler
    ProblemDetail pendingApprovalExists(PendingApprovalExistsException e, WebRequest request) {
        return problem(HttpStatus.CONFLICT, "PENDING_REQUEST_EXISTS", e.getMessage(), request);
    }

    @ExceptionHandler
    ProblemDetail invalid(InvalidEodRequestException e, WebRequest request) {
        return invalid(Map.of(EodRequests.NEXT_BUSINESS_DATE, e.getMessage()), request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var errors = new LinkedHashMap<String, String>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return ResponseEntity.badRequest().body(invalid(errors, request));
    }

    /** What Spring refuses by itself, such as a date that is not one, carries a code too. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var response = super.handleExceptionInternal(e, body, headers, status, request);
        if (status.is4xxClientError() && response != null && response.getBody() instanceof ProblemDetail problem) {
            problem.setProperty("code", "INVALID");
        }
        return response;
    }

    private static ProblemDetail invalid(Map<String, String> errors, WebRequest request) {
        var problem = problem(HttpStatus.BAD_REQUEST, "INVALID", "Invalid EOD request", request);
        problem.setProperty("errors", errors);
        return problem;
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
