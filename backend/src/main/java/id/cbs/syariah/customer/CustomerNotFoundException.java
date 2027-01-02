package id.cbs.syariah.customer;

/** No such CIF, or none that the staff member may see; the two are answered the same way. */
class CustomerNotFoundException extends RuntimeException {

    CustomerNotFoundException() {
        super("There is no customer with this CIF number");
    }
}
