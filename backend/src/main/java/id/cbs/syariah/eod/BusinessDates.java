package id.cbs.syariah.eod;

import java.time.LocalDate;

/** The bank's business date (ADR 0006). Use this for "today", never the wall clock. */
@FunctionalInterface
public interface BusinessDates {

    /** The current business date. */
    LocalDate today();
}
