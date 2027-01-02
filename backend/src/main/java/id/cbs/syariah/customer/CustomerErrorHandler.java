package id.cbs.syariah.customer;

import id.cbs.syariah.approval.PendingApprovalExistsException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;

/**
 * Problem details for the customer API, with a fixed {@code code} by which screens choose their own text,
 * and for invalid data an {@code errors} map of field to message. They name fields
 * and never repeat what was sent, because it is customer data.
 */
@RestControllerAdvice(assignableTypes = {CustomerController.class, EntityController.class})
class CustomerErrorHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler
    ProblemDetail notFound(CustomerNotFoundException e, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, "NOT_FOUND", e.getMessage(), request);
    }

    /** {@code existing} lists each customer's CIF number and home branch, and nothing else. */
    @ExceptionHandler
    ProblemDetail exists(CustomerExistsException e, WebRequest request) {
        var problem = problem(HttpStatus.CONFLICT, e.reason().name(), e.getMessage(), request);
        problem.setProperty("reason", e.reason());
        problem.setProperty("existing", e.matches());
        return problem;
    }

    @ExceptionHandler
    ProblemDetail pendingApprovalExists(PendingApprovalExistsException e, WebRequest request) {
        return problem(HttpStatus.CONFLICT, "PENDING_REQUEST_EXISTS", e.getMessage(), request);
    }

    @ExceptionHandler
    ProblemDetail invalid(InvalidCustomerException e, WebRequest request) {
        return invalid(e.fieldErrors(), request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.badRequest().body(invalid(fieldErrors(e.getBindingResult().getFieldErrors()), request));
    }

    /** As above, for an endpoint that also has constraints on its other parameters. */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var errors = new LinkedHashMap<String, String>();
        e.getBeanResults().forEach(result -> errors.putAll(fieldErrors(result.getFieldErrors())));
        e.getValueResults().forEach(result -> result.getResolvableErrors().forEach(
                error -> errors.putIfAbsent(result.getMethodParameter().getParameterName(), error.getDefaultMessage())));
        return ResponseEntity.badRequest().body(invalid(errors, request));
    }

    /** The parser's own message quotes the value, so only the path to it is used. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var path = e.getCause() instanceof JacksonException json ? path(json) : "";
        var problem = path.isEmpty()
                ? problem(HttpStatus.BAD_REQUEST, "INVALID", "The request body is not valid JSON", request)
                : invalid(Map.of(path, "is not a valid value"), request);
        return ResponseEntity.badRequest().body(problem);
    }

    private static String path(JacksonException e) {
        var path = new StringBuilder();
        for (var reference : e.getPath()) {
            if (reference.getPropertyName() == null) {
                path.append('[').append(reference.getIndex()).append(']');
            } else {
                path.append(path.isEmpty() ? "" : ".").append(reference.getPropertyName());
            }
        }
        return path.toString();
    }

    private static Map<String, String> fieldErrors(Iterable<FieldError> fieldErrors) {
        var errors = new LinkedHashMap<String, String>();
        fieldErrors.forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return errors;
    }

    private static ProblemDetail invalid(Map<String, String> errors, WebRequest request) {
        var problem = problem(HttpStatus.BAD_REQUEST, "INVALID", "Invalid customer data", request);
        problem.setProperty("errors", errors);
        return problem;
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
