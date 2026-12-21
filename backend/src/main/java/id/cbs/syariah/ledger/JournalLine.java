package id.cbs.syariah.ledger;

import id.cbs.syariah.shared.Money;

/** One line of a journal to be posted, numbered from 1 in posting order. */
/** One line of a journal; {@code addedByLedger} marks the RAK lines the ledger added to balance each branch. */
record JournalLine(int lineNumber, String role, String glAccountCode, String branchCode, Side side, Money amount,
        boolean addedByLedger) {}
