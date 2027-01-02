package id.cbs.syariah.deposit;

import id.cbs.syariah.shared.Money;
import java.util.Objects;

/**
 * Cash handed in or out for one account.
 *
 * @param amount more than zero
 * @param cashBranchCode the branch where the cash moved, which may be another than the account's
 * @param idempotencyKey chosen by the caller, unique per tenant among all postings
 */
public record CashMovement(String accountNumber, Money amount, String cashBranchCode, String idempotencyKey) {

    static final int MAX_KEY_LENGTH = 100;

    public CashMovement {
        Objects.requireNonNull(accountNumber, "accountNumber");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(cashBranchCode, "cashBranchCode");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        if (amount.isNegative() || amount.isZero()) {
            throw new IllegalArgumentException("The amount must be more than zero");
        }
        if (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException("idempotencyKey must be 1 to " + MAX_KEY_LENGTH + " characters, not blank");
        }
    }

    /** Leaves out the account and the amount. */
    @Override
    public String toString() {
        return "CashMovement[...]";
    }
}
