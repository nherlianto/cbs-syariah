package id.cbs.syariah.customer;

/**
 * What other modules may know about a customer.
 *
 * @param fullName an entity's name is without its legal form
 * @param homeBranchCode the branch the CIF belongs to
 * @param riskLevel the level in force
 */
public record CustomerSummary(String cifNumber, CustomerType customerType, String fullName, String homeBranchCode, RiskLevel riskLevel) {

    /** Leaves the name out, so that the summary can be logged. */
    @Override
    public String toString() {
        return "CustomerSummary[cifNumber=" + cifNumber + "]";
    }
}
