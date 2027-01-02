package id.cbs.syariah.customer;

import java.util.Optional;

/** Lookup of the current tenant's customers, for modules whose records belong to a CIF. */
public interface Customers {

    /**
     * The customer with this CIF number, in whichever branch. The lookup is not audited and applies no
     * branch rule: a caller that shows the result to staff does both.
     *
     * @throws IllegalStateException when there is no current tenant, whatever the number
     */
    Optional<CustomerSummary> find(String cifNumber);
}
