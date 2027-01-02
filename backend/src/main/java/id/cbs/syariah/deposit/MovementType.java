package id.cbs.syariah.deposit;

enum MovementType {
    CASH_DEPOSIT,
    CASH_WITHDRAWAL,
    /** Undoes an earlier movement whose journal was reversed. */
    REVERSAL
}
