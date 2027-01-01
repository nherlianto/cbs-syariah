package id.cbs.syariah.ledger;

/** One role of a journal template version: the side it posts to and its GL account. */
record TemplateLine(String role, Side side, String glAccountCode) {}
