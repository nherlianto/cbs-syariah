package id.cbs.syariah.eod;

/** The next date asked for is not allowed. */
class InvalidEodRequestException extends RuntimeException {

    InvalidEodRequestException(String message) {
        super(message);
    }
}
