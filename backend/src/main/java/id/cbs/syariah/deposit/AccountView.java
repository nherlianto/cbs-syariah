package id.cbs.syariah.deposit;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * One account, with a page of its movements, newest first.
 *
 * @param product the terms it was opened under
 */
record AccountView(String accountNumber, String cifNumber, String customerName, String branchCode, LocalDate openedOn, String balance,
        ProductView product, Movements movements) {

    record Movements(List<Row> content, int page, int size, long totalElements) {}

    /**
     * @param amount signed: a withdrawal is negative
     * @param reverses the sequence of the movement that this one undoes, or {@code null}
     */
    record Row(int sequence, LocalDate businessDate, Instant occurredAt, MovementType type, String amount, String balanceAfter,
            String cashBranchCode, String madeBy, Long journalNumber, Integer reverses) {

        static Row of(Movement m) {
            return new Row(m.sequence(), m.businessDate(), m.occurredAt(), m.type(), m.amount().amount().toPlainString(),
                    m.balanceAfter().amount().toPlainString(), m.cashBranchCode(), m.madeBy(), m.journalNumber(), m.reverses());
        }

        @Override
        public String toString() {
            return "Row[sequence=" + sequence + "]";
        }
    }

    /** Leaves out the customer and every amount. */
    @Override
    public String toString() {
        return "AccountView[accountNumber=" + accountNumber + "]";
    }
}
