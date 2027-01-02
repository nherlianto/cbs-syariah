package id.cbs.syariah.deposit;

/** The account's rules do not allow the movement. Nothing was changed, and the caller's transaction can only roll back. */
public class MovementRefusedException extends RuntimeException {

    /** Fixed, so that a caller can choose its own text. */
    public enum Code {
        ACCOUNT_NOT_FOUND,
        /** The first deposit must reach the product's minimum. */
        BELOW_MINIMUM_FIRST_DEPOSIT,
        /** A withdrawal must leave the product's minimum balance. */
        BELOW_MINIMUM_BALANCE,
        /** The key was used for a movement with another account, kind, amount or cash branch. */
        IDEMPOTENCY_KEY_REUSED
    }

    private final Code code;

    MovementRefusedException(Code code) {
        super("The movement was refused: " + code);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
