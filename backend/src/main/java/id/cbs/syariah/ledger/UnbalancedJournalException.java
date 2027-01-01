package id.cbs.syariah.ledger;

/** The posting's debits do not equal its credits. The ledger never adjusts a journal to make it balance. */
public class UnbalancedJournalException extends PostingRejectedException {

    public UnbalancedJournalException(String message) {
        super(message);
    }
}
