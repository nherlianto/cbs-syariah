package id.cbs.syariah.staff;

import id.cbs.syariah.approval.PendingApprovalExistsException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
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

/** Problem details for the staff API, with an {@code errors} map of field to message. */
@RestControllerAdvice(assignableTypes = {StaffController.class, PlatformStaffController.class})
class StaffErrorHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler
    ProblemDetail notFound(StaffMemberNotFoundException e, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, e.getMessage(), Map.of(), request);
    }

    @ExceptionHandler
    ProblemDetail unknownTenant(UnknownTenantException e, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, e.getMessage(), Map.of(), request);
    }

    @ExceptionHandler
    ProblemDetail tenantHasHqStaff(TenantHasHqStaffException e, WebRequest request) {
        return problem(HttpStatus.CONFLICT, e.getMessage(), Map.of(), request);
    }

    @ExceptionHandler
    ProblemDetail pendingApprovalExists(PendingApprovalExistsException e, WebRequest request) {
        return problem(HttpStatus.CONFLICT, e.getMessage(), Map.of(), request);
    }

    /** Keycloak's own error is logged by the adapter and never returned. */
    @ExceptionHandler
    ProblemDetail staffAccountsUnavailable(StaffAccountsUnavailableException e, WebRequest request) {
        return problem(HttpStatus.BAD_GATEWAY, "Keycloak could not apply the change, so nothing was changed",
                Map.of(), request);
    }

    @ExceptionHandler
    ProblemDetail invalid(InvalidStaffMemberException e, WebRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid staff member", e.fieldErrors(), request);
    }

    @ExceptionHandler
    ProblemDetail duplicate(DuplicateStaffMemberException e, WebRequest request) {
        return problem(HttpStatus.CONFLICT, e.getMessage(), Map.of(e.field(), "already exists"), request);
    }

    /** A concurrent request won the race between the service's check and the insert. */
    @ExceptionHandler
    ProblemDetail duplicateKey(DuplicateKeyException e, WebRequest request) {
        var field = duplicateField(e).orElseThrow(() -> e);
        return problem(HttpStatus.CONFLICT, "A staff member with this " + field + " already exists",
                Map.of(field, "already exists"), request);
    }

    /**
     * The field whose unique constraint (V4__tenancy.sql) was violated. The driver's message is
     * only inspected here, never returned, because it includes the duplicate value.
     */
    static Optional<String> duplicateField(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            var message = String.valueOf(t.getMessage());
            if (message.contains("\"staff_member_username_key\"")) {
                return Optional.of("username");
            }
            if (message.contains("\"staff_member_email_key\"")) {
                return Optional.of("email");
            }
        }
        return Optional.empty();
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "Invalid staff member", errors, request));
    }

    private static ProblemDetail problem(HttpStatus status, String detail, Map<String, String> errors, WebRequest request) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        if (request instanceof ServletWebRequest servlet) {
            problem.setInstance(URI.create(servlet.getRequest().getRequestURI()));
        }
        if (!errors.isEmpty()) {
            problem.setProperty("errors", errors);
        }
        return problem;
    }
}
