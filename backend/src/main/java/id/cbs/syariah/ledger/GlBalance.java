package id.cbs.syariah.ledger;

import id.cbs.syariah.shared.Money;

/**
 * The balance of one GL account in one branch's books.
 *
 * @param balance debits minus credits, so a normal credit balance, such as a tabungan's, is negative
 */
public record GlBalance(String glAccountCode, String branchCode, Money balance) {}
