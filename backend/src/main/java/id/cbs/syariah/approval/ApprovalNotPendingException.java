package id.cbs.syariah.approval;

import java.util.Locale;

/** The request was already decided, or has expired; answered with 409. */
class ApprovalNotPendingException extends RuntimeException {

    private final ApprovalStatus status;

    ApprovalNotPendingException(ApprovalStatus status) {
        super("The approval request is already " + status.name().toLowerCase(Locale.ROOT));
        this.status = status;
    }

    ApprovalStatus status() {
        return status;
    }
}
