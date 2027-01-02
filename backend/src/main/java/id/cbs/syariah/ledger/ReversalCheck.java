package id.cbs.syariah.ledger;

import id.cbs.syariah.ledger.ReversalConflictException.Reason;
import org.springframework.stereotype.Component;

/** What must hold for a journal to be reversed, both when it is asked for and when it is approved. */
@Component
class ReversalCheck {

    private final JooqJournalQueries queries;

    ReversalCheck(JooqJournalQueries queries) {
        this.queries = queries;
    }

    /**
     * The journal with all its lines.
     *
     * @throws JournalNotFoundException when the current tenant has no such journal
     * @throws ReversalConflictException when it is a reversal, or is already reversed
     */
    JournalView requireReversible(long number) {
        var journal = queries.find(number, null).orElseThrow(() -> new JournalNotFoundException(number));
        if (journal.reverses() != null) {
            throw new ReversalConflictException(Reason.IS_A_REVERSAL, "Journal " + number + " is itself a reversal");
        }
        if (journal.reversedBy() != null) {
            throw new ReversalConflictException(Reason.ALREADY_REVERSED, "Journal " + number + " is already reversed");
        }
        return journal;
    }
}
