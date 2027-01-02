package id.cbs.syariah.ledger;

/** A journal cannot be reversed, or not now; answered with 409 and the reason's name as {@code code}. */
class ReversalConflictException extends RuntimeException {

    enum Reason {
        ALREADY_REVERSED,
        IS_A_REVERSAL,
        POSTINGS_HELD
    }

    private final Reason reason;

    ReversalConflictException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    Reason reason() {
        return reason;
    }
}
