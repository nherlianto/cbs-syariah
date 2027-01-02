package id.cbs.syariah.approval;

import id.cbs.syariah.security.SystemActor;

/** For EOD, which expires what nobody decided in time. */
public interface ApprovalSweep {

    /**
     * Expires every request of the current tenant whose last decision date is before the business date, in
     * the caller's transaction, and audits each under {@code actor}. Call it once the date has moved. A
     * request that someone is deciding at that moment is left, and expires when it is next touched.
     *
     * @throws IllegalStateException when there is no tenant
     * @throws org.springframework.transaction.IllegalTransactionStateException without a transaction
     */
    void expireOverdue(SystemActor actor);
}
