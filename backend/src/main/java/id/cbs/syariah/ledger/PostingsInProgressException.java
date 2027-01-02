package id.cbs.syariah.ledger;

/** A posting that was under way did not finish in time, so EOD cannot start yet. The transaction can only roll back. */
public class PostingsInProgressException extends RuntimeException {

    PostingsInProgressException() {
        super("A posting in progress did not finish in time");
    }
}
