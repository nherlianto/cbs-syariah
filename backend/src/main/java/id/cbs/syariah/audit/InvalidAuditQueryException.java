package id.cbs.syariah.audit;

import java.util.Map;

/** A well-formed audit log request whose filters or paging make no sense. */
class InvalidAuditQueryException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    InvalidAuditQueryException(String field, String message) {
        super(field + ": " + message);
        this.fieldErrors = Map.of(field, message);
    }

    Map<String, String> fieldErrors() {
        return fieldErrors;
    }
}
