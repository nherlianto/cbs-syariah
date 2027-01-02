package id.cbs.syariah.businessdate;

import java.time.LocalDate;
import java.util.Optional;

/**
 * The current tenant's business date (ADR 0006, per tenant by ADR 0008). Use this for "today",
 * never the wall clock.
 */
@FunctionalInterface
public interface BusinessDates {

    /**
     * The current tenant's business date, or empty when the tenant has not been set up with one.
     *
     * @throws IllegalStateException when there is no current tenant
     */
    Optional<LocalDate> find();

    /**
     * The current tenant's business date.
     *
     * @throws IllegalStateException when there is no current tenant, or it has no business date
     */
    default LocalDate today() {
        return find().orElseThrow(() -> new IllegalStateException("There is no business date for the current tenant"));
    }
}
