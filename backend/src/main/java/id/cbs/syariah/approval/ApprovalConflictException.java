package id.cbs.syariah.approval;

/**
 * Thrown by a handler when an approved change can no longer be applied, for example because the record
 * changed since the request was made. Nothing is applied, the request stays Pending, and the checker
 * gets 409 with this message and code, which must not contain personal data.
 */
public class ApprovalConflictException extends RuntimeException {

    private final String code;

    /** @param code fixed, e.g. {@code RECORD_CHANGED}: screens choose their own text by it */
    public ApprovalConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    String code() {
        return code;
    }
}
