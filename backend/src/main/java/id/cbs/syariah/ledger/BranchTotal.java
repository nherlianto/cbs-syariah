package id.cbs.syariah.ledger;

import id.cbs.syariah.shared.Money;
import java.util.Objects;

/**
 * One branch's part of a subledger's total.
 *
 * @param side the side on which the control account carries it: {@code CREDIT} for funding, {@code DEBIT}
 *     for financing
 */
public record BranchTotal(String branchCode, Side side, Money total) {

    public BranchTotal {
        Objects.requireNonNull(branchCode, "branchCode");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(total, "total");
    }

    /** Debits minus credits, as in {@link GlBalance}. */
    Money asBalance() {
        return side == Side.DEBIT ? total : total.negate();
    }
}
