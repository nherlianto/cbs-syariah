package id.cbs.syariah.deposit;

/**
 * Moves cash into and out of an account of the current tenant, in the caller's transaction, which must exist. The
 * movement, the new balance and the journal commit together with whatever the caller records.
 *
 * <p>The caller decides what its staff may do: their role, the accounts they may serve, their limits, and the
 * approval of cash above them. This applies the rules of the account itself, and audits the movement.
 *
 * <p>Repeating a call with the same idempotency key and the same content returns the first result and changes
 * nothing; the result says so, and the caller must then skip its own records too. The account's row is locked
 * until the transaction ends. A caller that serves two accounts in one transaction takes them in order of
 * account number, or two such callers could wait for each other.
 *
 * <p>Besides {@link MovementRefusedException}, the ledger's own refusals pass through, above all
 * {@link id.cbs.syariah.ledger.PostingsHeldException} while EOD runs. After any of them the transaction can only
 * roll back.
 */
public interface TabunganCash {

    /** @throws MovementRefusedException when the account does not exist, or the first deposit is too small */
    MovementResult deposit(CashMovement movement);

    /** @throws MovementRefusedException when the account does not exist, or too little would be left in it */
    MovementResult withdraw(CashMovement movement);
}
