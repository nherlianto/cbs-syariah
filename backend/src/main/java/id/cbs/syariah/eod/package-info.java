/**
 * End of day (ADR 0006): closes a tenant's business date and opens the next. HQ asks for a run, and another
 * HQ staff member approves it (ADR 0011). The ledger then refuses the tenant's postings while the run
 * writes the GL balances, compares every subledger with its control account, and moves the date. A run
 * that fails leaves the date as it was; the date is then closed by a new run, which repeats every step.
 */
package id.cbs.syariah.eod;
