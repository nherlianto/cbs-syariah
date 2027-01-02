package id.cbs.syariah.eod;

/** EOD cannot start as asked, because of the state the tenant is in. */
class EodConflictException extends RuntimeException {

    enum Reason {
        /** The date asked for is not the current business date: closed already, or not reached. */
        BUSINESS_DATE_CHANGED,
        EOD_ALREADY_RUNNING
    }

    private final Reason reason;

    EodConflictException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    Reason reason() {
        return reason;
    }
}
