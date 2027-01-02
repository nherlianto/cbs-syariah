package id.cbs.syariah.deposit;

import java.time.LocalDate;

/** One of a customer's accounts. Amounts are text, so that a screen loses no digit. */
record AccountSummary(String accountNumber, String productCode, String productName, String branchCode, LocalDate openedOn, String balance) {

    /** Leaves out the balance. */
    @Override
    public String toString() {
        return "AccountSummary[accountNumber=" + accountNumber + "]";
    }
}
