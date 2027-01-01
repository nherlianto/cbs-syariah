package id.cbs.syariah.approval;

/** The current tenant has no Approval Request with this id. */
class ApprovalNotFoundException extends RuntimeException {

    ApprovalNotFoundException(long id) {
        super("No approval request with id " + id);
    }
}
