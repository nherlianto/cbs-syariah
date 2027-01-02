/**
 * Customer records (CIF, issue #35): one per person and tenant, for adult Indonesian citizens who act
 * for themselves. Branch staff ask for a registration or change, and a second staff member approves it
 * (ADR 0011). Every risk level a customer has had is kept. Other modules look a CIF up through
 * {@link id.cbs.syariah.customer.Customers}.
 *
 * <p>Screening against DTTOT and DPPSPM is not built yet, so no real customer may be registered.
 *
 * <p>Customer data never goes into a URL, a log or an exception message: errors name fields, not values.
 */
package id.cbs.syariah.customer;
