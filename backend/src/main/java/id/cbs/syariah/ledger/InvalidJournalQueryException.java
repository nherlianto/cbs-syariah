package id.cbs.syariah.ledger;

import java.util.Map;

/** A well-formed journal inquiry whose filters or paging make no sense. */
class InvalidJournalQueryException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    InvalidJournalQueryException(String field, String message) {
        super(field + ": " + message);
        this.fieldErrors = Map.of(field, message);
    }

    Map<String, String> fieldErrors() {
        return fieldErrors;
    }
}
