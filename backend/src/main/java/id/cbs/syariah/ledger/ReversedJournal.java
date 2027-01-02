package id.cbs.syariah.ledger;

import java.time.LocalDate;

/**
 * A journal that is being reversed, as each {@link SubledgerReversal} is told of it.
 *
 * @param number the number of the original journal, as {@link Ledger#post} returned it
 * @param reference the reference it was posted with
 * @param businessDate the date the reversal posts on, which may be later than the original's
 */
public record ReversedJournal(long number, String reference, LocalDate businessDate) {

    /** Leaves out the reference, which may lead to a customer. */
    @Override
    public String toString() {
        return "ReversedJournal[number=" + number + ", businessDate=" + businessDate + "]";
    }
}
