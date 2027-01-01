package id.cbs.syariah.ledger;

import id.cbs.syariah.shared.Money;
import java.util.Objects;

/**
 * An amount posted in one role of the journal template, in one branch's books. A customer-account
 * role goes to the account's home branch, a cash role to the branch where the cash moved (ADR 0013).
 *
 * @param role the template role, e.g. {@code CASH} or {@code CUSTOMER_ACCOUNT}
 * @param branchCode the branch whose books the line falls in
 * @param amount already rounded; the ledger never rounds. {@link Ledger#post} rejects an amount that is
 *     not positive, rather than this constructor, so that the rejection also rolls back the caller
 */
public record PostingAmount(String role, String branchCode, Money amount) {

    static final int MAX_BRANCH_CODE_LENGTH = 10;

    public PostingAmount {
        Codes.requireCode(role, "role");
        Objects.requireNonNull(branchCode, "branchCode");
        if (branchCode.isBlank() || branchCode.length() > MAX_BRANCH_CODE_LENGTH) {
            throw new IllegalArgumentException("branchCode must be 1 to " + MAX_BRANCH_CODE_LENGTH + " characters");
        }
        Objects.requireNonNull(amount, "amount");
    }
}
