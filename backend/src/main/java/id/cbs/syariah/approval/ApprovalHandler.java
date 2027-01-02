package id.cbs.syariah.approval;

import id.cbs.syariah.security.StaffUser;

/**
 * Implemented by the module that owns a kind of Approval Request, as one Spring bean per kind. It can
 * only narrow who may check: the maker and the staff member a request is about are always refused.
 */
public interface ApprovalHandler {

    /** The kind this handler applies, e.g. {@code STAFF_MEMBER_CREATE}. */
    String kind();

    /**
     * Whether this staff member may check, and so also see, every request of this kind in their own
     * tenant. It is not told which request, because listings filter by kind in the database. Judge only
     * the role: a request made with a {@code branchCode} is already hidden from other branches' staff.
     */
    boolean mayCheck(StaffUser staff);

    /**
     * Applies the approved change, in the transaction that marks the request Approved, so both commit
     * or neither does. It must lock the subject, check that it still matches {@code before} and that
     * the change is still valid, and audit the change under the checker with the request's id. A call
     * to another system comes last and must be safe to repeat, since a failed approval is retried.
     *
     * @throws ApprovalConflictException when the change can no longer be applied
     * @throws ApprovalUnavailableException when another system failed, so approving again may work
     */
    void apply(ApprovalRequest request, StaffUser checker);
}
