package id.cbs.syariah.customer;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/** The CIF of an individual. Its number and home branch never change. */
record Customer(String cifNumber, String homeBranchCode, CustomerData customer) implements Cif {

    static final String CIF_NUMBER = "[0-9]{10}";
    static final String CIF_NUMBER_MESSAGE = "must be 10 digits";

    @Override
    @JsonProperty
    public CustomerType customerType() {
        return CustomerType.INDIVIDUAL;
    }

    @Override
    @JsonIgnore
    public CustomerSummary summary() {
        return new CustomerSummary(cifNumber, customerType(), customer.fullName(), homeBranchCode, customer.riskLevel());
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "Customer[cifNumber=" + cifNumber + "]";
    }
}
