package id.cbs.syariah.ledger;

/**
 * The posting API every money movement goes through (ADR 0003, ADR 0013). A product module changes
 * its subledger and calls {@link #post} in the same transaction, so the subledger change and its
 * journal commit or roll back together.
 */
public interface Ledger {

    /**
     * Posts one balanced journal for the current tenant, in the caller's transaction, which must
     * exist. The journal template for the posting's transaction type and product that is in force on
     * the tenant's current business date gives each role its side and GL account; the caller never
     * names a GL account. When the lines fall in more than one branch, RAK lines are added so that each
     * branch balances. The journal carries the business date, the wall-clock time, the template
     * version, the reference and who acted, and takes the tenant's next journal number.
     *
     * <p>Posting again with an idempotency key the tenant has already used, with the same transaction
     * type, product, reference and amounts by role and branch, returns that journal's number and posts
     * nothing; reusing the key for anything else is rejected. The result then says so, and the caller must
     * roll back or skip its own subledger change, which the first posting already covered. The business date
     * and the staff member may differ between the two calls.
     *
     * <p>Post last in the transaction: the tenant's journal counter is held until the caller's
     * transaction ends, so every other posting of the tenant waits for it. A rolled-back posting gives
     * its number back. The caller's transaction must be READ COMMITTED (the default), so that a
     * concurrent retry that committed while this posting waited for the number is seen.
     *
     * <p>Make the subledger change and this call in the same transaction scope. A rejection marks that scope
     * rollback-only; with {@code NESTED} or {@code REQUIRES_NEW} around this call alone, a caller that catches
     * the rejection could still commit its own change.
     *
     * <p>The journal records who posted it, but the ledger writes no audit record: the calling module
     * audits the business action (the deposit, the withdrawal) it posts for, in the same transaction.
     *
     * @return the posted journal's number, or that of the journal already posted with this key
     * @throws UnbalancedJournalException when debits do not equal credits; nothing is posted
     * @throws PostingRejectedException when an amount is not positive, there is no template in force, a
     *     role is not in the template, a branch is unknown, RAK is needed but not configured, or the key
     *     was used for a different posting; nothing is posted
     * @throws PostingsHeldException when EOD is closing the tenant's business date, or closed it since this
     *     posting read it; nothing is posted. Only EOD itself posts then, on the date being closed
     * @throws IllegalStateException when the transaction has no tenant, or neither a staff member nor EOD is
     *     acting
     * @throws org.springframework.transaction.IllegalTransactionStateException when called outside a
     *     transaction
     */
    PostedJournal post(Posting posting);
}
