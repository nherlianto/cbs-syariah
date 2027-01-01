package id.cbs.syariah.approval;

import java.util.Objects;

/**
 * Thrown by a handler when another system failed while it applied a change. Nothing is applied, the
 * request stays Pending with the error code recorded, and the checker gets 502 and may approve again.
 * The cause is never shown or stored.
 */
public class ApprovalUnavailableException extends RuntimeException {

    private final String errorCode;

    /** @param errorCode a fixed code for the failure, e.g. {@code KEYCLOAK_UNAVAILABLE}, at most 64 characters */
    public ApprovalUnavailableException(String errorCode, Throwable cause) {
        super("The approval could not be applied: " + errorCode, cause);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
    }

    public String errorCode() {
        return errorCode;
    }
}
