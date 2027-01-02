package id.cbs.syariah.approval;

import id.cbs.syariah.security.StaffUser;

/** Where a module asks for a sensitive action instead of performing it (ADR 0011). */
public interface Approvals {

    /**
     * Makes a Pending Approval Request and returns its id. Nothing else changes until a checker
     * approves it and the kind's {@link ApprovalHandler} applies it. Runs in the caller's transaction
     * and is audited there. The caller checks first that the maker may ask for this, and that the
     * change is valid now, and names the branch when the record belongs to one; the handler must check its validity again when it applies it.
     *
     * @throws PendingApprovalExistsException when the subject already has a Pending request that has
     *     not expired. The caller's transaction can then only roll back
     * @throws IllegalStateException when there is no tenant, the maker belongs to another one, or no
     *     handler is registered for the kind
     * @throws org.springframework.transaction.IllegalTransactionStateException without a transaction
     */
    long request(NewApprovalRequest request, StaffUser maker);
}
