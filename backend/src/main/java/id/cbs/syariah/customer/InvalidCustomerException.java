package id.cbs.syariah.customer;

import java.util.Map;

/** A submission or search that is well-formed but breaks a rule. Messages name fields, never values. */
class InvalidCustomerException extends RuntimeException {

    private final transient Map<String, String> fieldErrors;

    InvalidCustomerException(Map<String, String> fieldErrors) {
        super("Invalid: " + String.join(", ", fieldErrors.keySet()));
        this.fieldErrors = Map.copyOf(fieldErrors);
    }

    Map<String, String> fieldErrors() {
        return fieldErrors;
    }
}
