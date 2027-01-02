package id.cbs.syariah.deposit;

import id.cbs.syariah.shared.Money;

/**
 * What a movement did.
 *
 * @param balance the account's balance right after the movement
 * @param alreadyDone whether an earlier call with the same key did it, and this one changed nothing
 */
public record MovementResult(long journalNumber, Money balance, boolean alreadyDone) {

    /** Leaves out the balance. */
    @Override
    public String toString() {
        return "MovementResult[journalNumber=" + journalNumber + ", alreadyDone=" + alreadyDone + "]";
    }
}
