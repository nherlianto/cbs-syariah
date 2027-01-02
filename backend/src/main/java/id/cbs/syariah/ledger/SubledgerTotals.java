package id.cbs.syariah.ledger;

import java.util.List;

/**
 * Implemented by each product module, as one Spring bean per product: the total of its subledger, which EOD
 * compares with the product's control account (ADR 0013). The product also needs a {@link SubledgerReversal}
 * bean with the same name, or the application does not start.
 */
public interface SubledgerTotals {

    /** The product code, as used in {@link Posting}, e.g. {@code TABUNGAN_WADIAH}. */
    String product();

    /**
     * The sum of the current tenant's account balances in each home branch, read in the caller's
     * transaction. A branch left out counts as zero. An exception
     * from here goes to the application log, so its text must not hold customer data.
     */
    List<BranchTotal> totals();
}
