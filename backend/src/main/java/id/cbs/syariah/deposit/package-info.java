/**
 * Funding accounts. So far tabungan wadiah (issue #53): products, whose every version carries a DPS approval;
 * accounts, which branch staff ask for and a second staff member approves (ADR 0011); and their movements. Other
 * modules move cash through {@link id.cbs.syariah.deposit.TabunganCash}, which changes the balance and posts the
 * journal in one transaction. Tabungan mudharabah and deposito will join with terms of their own.
 *
 * <p>A wadiah balance is what the bank keeps for the customer: it never goes below zero. A bonus is voluntary and
 * decided afterwards, so nothing here holds or shows a rate.
 *
 * <p>An account number may stand in a URL, as a CIF number may (issue #53, C5). Names, balances and amounts go
 * neither there nor into a log or an exception message.
 */
package id.cbs.syariah.deposit;
