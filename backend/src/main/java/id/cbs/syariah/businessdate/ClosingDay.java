package id.cbs.syariah.businessdate;

import java.time.LocalDate;

/**
 * The current tenant's business date as something that EOD closes. Only the {@code eod} module holds,
 * releases and advances it; the ledger reads it to refuse postings meanwhile.
 *
 * <p>Everything here needs a tenant and runs in the caller's transaction. Lock the day after the tenant's
 * journal counter, never before: a posting holds the counter while it reads the day.
 */
public interface ClosingDay {

    /** The business date, and whether EOD is closing it. */
    record Day(LocalDate date, boolean eodRunning) {}

    /** As committed now. */
    Day current();

    /** As {@link #current}, locked until the transaction ends. */
    Day lock();

    /** Marks EOD as running, from when on the ledger refuses postings. */
    void hold();

    /** Ends EOD without moving the date. */
    void release();

    /** Ends EOD and opens {@code next}, which must be later than the current date. */
    void advance(LocalDate next);
}
