package id.cbs.syariah.customer;

/** One customer's record, of either type. */
sealed interface Cif permits Customer, Entity {

    CustomerType customerType();

    String cifNumber();

    String homeBranchCode();

    CustomerSummary summary();
}
