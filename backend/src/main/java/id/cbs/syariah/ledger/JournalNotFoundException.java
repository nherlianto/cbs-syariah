package id.cbs.syariah.ledger;

/** No journal with this number has a line the caller may see. */
class JournalNotFoundException extends RuntimeException {

    JournalNotFoundException(long number) {
        super("Journal " + number + " not found");
    }
}
