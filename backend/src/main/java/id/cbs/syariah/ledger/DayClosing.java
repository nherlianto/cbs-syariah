package id.cbs.syariah.ledger;

import java.util.List;

/**
 * The ledger's part of EOD (ADR 0013), for the {@code eod} module only. Each call runs in the caller's
 * transaction, for the current tenant and its current business date.
 */
public interface DayClosing {

    /**
     * Waits for the tenant's postings in progress, and makes new ones wait until the transaction ends. A
     * transaction that marks EOD as running after this call leaves no posting that has not seen it. From here
     * on, the transaction waits at most ten seconds for any lock.
     *
     * @throws PostingsInProgressException when postings are still in progress after that time
     */
    void awaitPostings();

    /** Writes every GL balance at the current business date, replacing what an earlier run wrote for it. */
    void writeSnapshot();

    /**
     * Every difference, per product and branch, between the subledgers and the control accounts in the
     * snapshot just written. A missing total, balance or control account counts as zero.
     */
    List<ControlAccountMismatch> compareControlAccounts();
}
