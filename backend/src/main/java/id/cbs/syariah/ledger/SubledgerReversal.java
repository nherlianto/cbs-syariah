package id.cbs.syariah.ledger;

/**
 * Implemented by every module that keeps balances or other records of its own beside the journals: one Spring
 * bean for each product with a {@link SubledgerTotals}, and one for any other such module. When a journal is
 * reversed (ADR 0013), the ledger asks all of them, because one journal can touch several.
 *
 * <p>The bean must not need {@code Approvals}, not even indirectly: approvals need their handlers, and the one
 * for reversals needs this.
 */
public interface SubledgerReversal {

    /** The product code, as in {@link SubledgerTotals#product()}, or the module's own name. Unique. */
    String name();

    /**
     * Undoes what this module recorded for the journal, in the caller's transaction, which also posts the
     * reversal. Does nothing when it recorded nothing for it: a journal without its subledger change is a
     * mismatch that only a reversal corrects. Lock accounts in the order in which this module locks them when
     * it posts, and do not post from here.
     *
     * @throws ReversalRefusedException when it cannot be undone; then nothing is reversed anywhere
     */
    void undo(ReversedJournal journal);
}
