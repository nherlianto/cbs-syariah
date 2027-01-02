/**
 * Each tenant's business date (ADR 0006): "today" for everything the bank records. Every module reads
 * it through {@link id.cbs.syariah.businessdate.BusinessDates}. Only EOD moves it. It is a module of its
 * own because EOD needs modules, such as the ledger and the audit log, that themselves read the date.
 */
package id.cbs.syariah.businessdate;
