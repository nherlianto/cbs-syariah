package id.cbs.syariah.approval;

/** The subject already has a Pending Approval Request, so another cannot be made; answered with 409. */
public class PendingApprovalExistsException extends RuntimeException {

    PendingApprovalExistsException() {
        super("There is already a pending approval request for this record");
    }
}
