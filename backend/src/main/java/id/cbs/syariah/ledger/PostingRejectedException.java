package id.cbs.syariah.ledger;

/**
 * The ledger refused a posting and posted nothing. The message names codes, roles and branches,
 * never amounts or customer data.
 */
public class PostingRejectedException extends RuntimeException {

    public PostingRejectedException(String message) {
        super(message);
    }
}
