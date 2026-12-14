package id.cbs.syariah.eod;

import java.time.LocalDate;

/**
 * The current tenant's business date (ADR 0006, per tenant by ADR 0008). Use this for "today",
 * never the wall clock.
 */
@FunctionalInterface
public interface BusinessDates {

    /**
     * The current tenant's business date.
     *
     * @throws IllegalStateException when there is no current tenant, or it has no business date
     */
    LocalDate today();
}
