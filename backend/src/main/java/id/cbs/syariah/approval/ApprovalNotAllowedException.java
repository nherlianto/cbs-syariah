package id.cbs.syariah.approval;

/** This staff member may not take this decision on this request; answered with 403. */
class ApprovalNotAllowedException extends RuntimeException {

    ApprovalNotAllowedException(String message) {
        super(message);
    }
}
