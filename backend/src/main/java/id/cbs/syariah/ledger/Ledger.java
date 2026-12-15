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
     * version, the reference and the acting staff member, and takes the tenant's next journal number.
     *
     * <p>Posting again with an idempotency key the tenant has already used, with the same transaction
     * type, product, reference and amounts by role and branch, returns that journal's number and posts
     * nothing; reusing the key for anything else is rejected. The number is held until the caller's
     * transaction ends, so every other posting of the tenant waits for it; a rolled-back posting gives
     * its number back. The caller's transaction must be READ COMMITTED (the default), so that a
     * concurrent retry that committed while this posting waited for the number is seen.
     *
     * <p>The journal records who posted it, but the ledger writes no audit record: the calling module
     * audits the business action (the deposit, the withdrawal) it posts for, in the same transaction.
     *
     * @return the number of the posted journal, or of the journal already posted with this key
     * @throws UnbalancedJournalException when debits do not equal credits; nothing is posted
     * @throws PostingRejectedException when there is no template in force, a role is not in the
     *     template, a branch is unknown, RAK is needed but not configured, or the key was used for a
     *     different posting; nothing is posted
     * @throws IllegalStateException when no staff member of a tenant is acting
     * @throws org.springframework.transaction.IllegalTransactionStateException when called outside a
     *     transaction
     */
    long post(Posting posting);
}
