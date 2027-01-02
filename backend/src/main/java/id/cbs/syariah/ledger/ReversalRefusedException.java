package id.cbs.syariah.ledger;

/**
 * Thrown by a {@link SubledgerReversal} that cannot undo its part, for example because the customer has
 * already withdrawn the money. Nothing is reversed, and the checker gets 409 with the code and message, which
 * must not hold customer data.
 */
public class ReversalRefusedException extends RuntimeException {

    private final String code;

    /** @param code fixed, upper-case letters, digits and underscores: screens choose their own text by it */
    public ReversalRefusedException(String code, String message) {
        super(message);
        this.code = Codes.requireCode(code, "code");
    }

    public String code() {
        return code;
    }
}
