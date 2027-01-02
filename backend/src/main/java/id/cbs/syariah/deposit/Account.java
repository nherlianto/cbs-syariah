package id.cbs.syariah.deposit;

import id.cbs.syariah.shared.Money;
import java.time.LocalDate;

/** One tabungan. Only its balance changes. */
record Account(String accountNumber, String cifNumber, String productCode, int productVersion, String branchCode, LocalDate openedOn,
        Money balance) {

    /** Leaves out the balance. */
    @Override
    public String toString() {
        return "Account[accountNumber=" + accountNumber + "]";
    }
}
