package id.cbs.syariah.staff;

/**
 * Keycloak could not apply a change, so neither it nor the directory changed; answered with 502.
 * The cause is kept for the server log only and never returned to the caller.
 */
class StaffAccountsUnavailableException extends RuntimeException {

    StaffAccountsUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
