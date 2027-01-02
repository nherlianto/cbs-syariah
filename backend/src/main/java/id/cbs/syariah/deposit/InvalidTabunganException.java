package id.cbs.syariah.deposit;

import java.util.Map;

/** A request that breaks a rule no field's own constraint expresses. */
class InvalidTabunganException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    InvalidTabunganException(String field, String message) {
        super("Invalid " + field);
        this.fieldErrors = Map.of(field, message);
    }

    Map<String, String> fieldErrors() {
        return fieldErrors;
    }
}
