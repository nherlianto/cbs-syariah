package id.cbs.syariah.ledger;

import id.cbs.syariah.shared.Money;

/**
 * A product whose subledger differs from its control account in one branch.
 *
 * @param glAccountCode the control account, or {@code null} when the product has none
 * @param subledger what the product's module reports, as debits minus credits
 * @param controlAccount the GL balance, as debits minus credits
 */
public record ControlAccountMismatch(
        String product, String branchCode, String glAccountCode, Money subledger, Money controlAccount) {}
