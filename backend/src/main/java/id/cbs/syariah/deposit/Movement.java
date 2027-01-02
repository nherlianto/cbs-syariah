package id.cbs.syariah.deposit;

import id.cbs.syariah.shared.Money;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One change of a balance.
 *
 * @param amount signed: a withdrawal is negative
 * @param journalNumber {@code null} for a reversal, whose journal is linked to that of the original
 * @param idempotencyKey {@code null} for a reversal
 * @param reverses the sequence of the movement that this one undoes, or {@code null}
 */
record Movement(String accountNumber, int sequence, MovementType type, Money amount, Money balanceAfter, String cashBranchCode,
        LocalDate businessDate, Instant occurredAt, String madeBy, Long journalNumber, String idempotencyKey, Integer reverses) {

    /** Leaves out the amounts. */
    @Override
    public String toString() {
        return "Movement[sequence=" + sequence + ", type=" + type + "]";
    }
}
