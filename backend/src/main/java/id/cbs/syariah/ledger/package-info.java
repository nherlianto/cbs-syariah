/**
 * The general ledger (ADR 0003, ADR 0013): each tenant's chart of accounts, its versioned journal
 * templates, and the append-only, gaplessly numbered journals every money movement posts through
 * {@link id.cbs.syariah.ledger.Ledger}. Product modules name a transaction type, product and roles;
 * the template in force on the business date maps each role to a side and GL account, and the ledger
 * adds RAK lines so each branch's books balance. Staff read journals through {@code GET /api/journals}.
 */
package id.cbs.syariah.ledger;
