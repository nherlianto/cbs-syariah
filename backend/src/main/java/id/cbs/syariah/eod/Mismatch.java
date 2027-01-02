package id.cbs.syariah.eod;

import id.cbs.syariah.ledger.ControlAccountMismatch;

/**
 * A {@link ControlAccountMismatch} as it is stored and shown. Amounts are text, so that no JSON reader
 * loses a digit, and are debits minus credits.
 */
record Mismatch(String product, String branchCode, String glAccountCode, String subledger, String controlAccount) {

    static Mismatch of(ControlAccountMismatch m) {
        return new Mismatch(m.product(), m.branchCode(), m.glAccountCode(), m.subledger().amount().toPlainString(),
                m.controlAccount().amount().toPlainString());
    }
}
