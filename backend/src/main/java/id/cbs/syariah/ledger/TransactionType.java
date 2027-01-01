package id.cbs.syariah.ledger;

/**
 * A kind of business event that moves money; with the product it selects the journal template.
 * Templates are tenant configuration, so a type is only a code here.
 *
 * @param code upper-case letters, digits and underscores, starting with a letter, at most 40 characters
 */
public record TransactionType(String code) {

    /** Cash paid in at a teller to a tabungan (wadiah or mudharabah). */
    public static final TransactionType TABUNGAN_CASH_DEPOSIT = new TransactionType("TABUNGAN_CASH_DEPOSIT");

    /** Cash paid out at a teller from a tabungan (wadiah or mudharabah). */
    public static final TransactionType TABUNGAN_CASH_WITHDRAWAL = new TransactionType("TABUNGAN_CASH_WITHDRAWAL");

    public TransactionType {
        Codes.requireCode(code, "transactionType");
    }

    @Override
    public String toString() {
        return code;
    }
}
