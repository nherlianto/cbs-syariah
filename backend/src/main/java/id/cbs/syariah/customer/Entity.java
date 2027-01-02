package id.cbs.syariah.customer;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/** The CIF of an entity. Its number and home branch never change. */
record Entity(String cifNumber, String homeBranchCode, EntityData entity) implements Cif {

    @Override
    @JsonProperty
    public CustomerType customerType() {
        return CustomerType.ENTITY;
    }

    @Override
    @JsonIgnore
    public CustomerSummary summary() {
        return new CustomerSummary(cifNumber, customerType(), entity.name(), homeBranchCode, entity.riskLevel());
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "Entity[cifNumber=" + cifNumber + "]";
    }
}
