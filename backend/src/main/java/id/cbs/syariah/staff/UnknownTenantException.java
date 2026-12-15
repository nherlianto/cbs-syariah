package id.cbs.syariah.staff;

/** The tenant named in a platform request has not been set up (it has no business date). */
class UnknownTenantException extends RuntimeException {

    UnknownTenantException() {
        super("No such tenant");
    }
}
