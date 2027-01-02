package id.cbs.syariah.ledger;

import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.ledger.ReversalConflictException.Reason;
import id.cbs.syariah.security.CurrentTenant;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Posts a reversal and has every subledger undo its part, in the caller's transaction (ADR 0013). Only
 * {@link ReversalHandler} calls it, so no journal is reversed without an approval.
 */
@Service
class Reversals {

    /** The reversal that was posted. */
    record PostedReversal(long number, LocalDate businessDate) {}

    private final ReversalCheck check;
    private final JooqJournals journals;
    private final ClosingDay closingDay;
    private final CurrentTenant currentTenant;
    private final Clock clock;
    private final List<SubledgerReversal> subledgers;

    Reversals(ReversalCheck check, JooqJournals journals, ClosingDay closingDay, CurrentTenant currentTenant, Clock clock,
            List<SubledgerReversal> subledgers, List<SubledgerTotals> totals) {
        this.check = check;
        this.journals = journals;
        this.closingDay = closingDay;
        this.currentTenant = currentTenant;
        this.clock = clock;
        // Always asked in the same order, so that two reversals at once lock in the same order.
        this.subledgers = new ArrayList<>(subledgers);
        this.subledgers.sort(Comparator.comparing(SubledgerReversal::name));
        var names = new HashSet<String>();
        for (var subledger : this.subledgers) {
            if (!names.add(subledger.name())) {
                throw new IllegalStateException("Two subledger reversals with the name " + subledger.name());
            }
        }
        for (var total : totals) {
            if (!names.contains(total.product())) {
                throw new IllegalStateException("The product " + total.product()
                        + " has a subledger but no SubledgerReversal, so reversing its journals would leave the two different");
            }
        }
    }

    /**
     * @param postedBy the staff member whose approval this is
     * @throws JournalNotFoundException when the current tenant has no such journal
     * @throws ReversalConflictException when it cannot be reversed, or EOD holds postings
     * @throws ReversalRefusedException when a subledger cannot undo its part
     */
    @Transactional(propagation = Propagation.MANDATORY)
    PostedReversal reverse(long number, String postedBy) {
        currentTenant.require();
        var original = check.requireReversible(number);
        var today = closingDay.current().date();
        // Subledgers first and the counter last, as in every posting; the other way round could deadlock.
        for (var subledger : subledgers) {
            subledger.undo(new ReversedJournal(number, original.reference(), today));
        }
        long reversal = journals.lockCounter() + 1;
        // Another transaction may have reversed it, or EOD begun, while this one waited for the counter.
        check.requireReversible(number);
        var day = closingDay.current();
        if (day.eodRunning() || !day.date().equals(today)) {
            throw new ReversalConflictException(Reason.POSTINGS_HELD, "EOD is closing the business date");
        }
        journals.insertReversal(reversal, number, today, clock.instant(), postedBy);
        return new PostedReversal(reversal, today);
    }
}
