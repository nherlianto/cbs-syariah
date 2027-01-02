package id.cbs.syariah.customer;

/** A CIF. Its number and home branch never change. */
record Customer(String cifNumber, String homeBranchCode, CustomerData customer) {

    static final String CIF_NUMBER = "[0-9]{10}";
    static final String CIF_NUMBER_MESSAGE = "must be 10 digits";

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "Customer[cifNumber=" + cifNumber + "]";
    }
}
