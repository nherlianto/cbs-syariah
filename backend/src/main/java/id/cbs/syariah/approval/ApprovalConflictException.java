package id.cbs.syariah.approval;

/**
 * Thrown by a handler when an approved change can no longer be applied, for example because the record
 * changed since the request was made. Nothing is applied, the request stays Pending, and the checker
 * gets 409 with this message, which must not contain personal data.
 */
public class ApprovalConflictException extends RuntimeException {

    public ApprovalConflictException(String message) {
        super(message);
    }
}
