package id.cbs.syariah.ledger;

/**
 * The tenant's EOD is closing the business date, or closed it while this posting was under way, so nothing
 * was posted. Trying again later can succeed. The calling module tells its user that EOD is running.
 */
public class PostingsHeldException extends RuntimeException {

    PostingsHeldException() {
        super("Postings are held while EOD closes the business date");
    }
}
