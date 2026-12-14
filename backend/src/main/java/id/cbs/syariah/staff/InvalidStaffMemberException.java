package id.cbs.syariah.staff;

import java.util.Map;

/** A request that is well-formed but breaks a directory rule, such as naming an unknown branch. */
class InvalidStaffMemberException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    InvalidStaffMemberException(String field, String message) {
        super(field + ": " + message);
        this.fieldErrors = Map.of(field, message);
    }

    Map<String, String> fieldErrors() {
        return fieldErrors;
    }
}
