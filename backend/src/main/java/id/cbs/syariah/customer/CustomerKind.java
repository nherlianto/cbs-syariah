package id.cbs.syariah.customer;

import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;

/**
 * The kinds of Approval Request about customers. Who may check depends on the kind, so a customer who is,
 * was or becomes high risk has kinds of their own, which only HQ checks (issue #35, C4).
 */
enum CustomerKind {
    CUSTOMER_CREATE(false),
    CUSTOMER_CREATE_HIGH_RISK(true),
    CUSTOMER_UPDATE(false),
    CUSTOMER_UPDATE_HIGH_RISK(true);

    private final boolean highRisk;

    CustomerKind(boolean highRisk) {
        this.highRisk = highRisk;
    }

    static CustomerKind forRegistration(CustomerData asked) {
        return asked.riskLevel() == RiskLevel.HIGH ? CUSTOMER_CREATE_HIGH_RISK : CUSTOMER_CREATE;
    }

    static CustomerKind forChange(CustomerData before, CustomerData after) {
        return before.riskLevel() == RiskLevel.HIGH || after.riskLevel() == RiskLevel.HIGH
                ? CUSTOMER_UPDATE_HIGH_RISK : CUSTOMER_UPDATE;
    }

    /** The approval module adds the branch rule. */
    boolean mayBeCheckedBy(StaffUser staff) {
        return staff.hasRole(StaffRole.HQ) || (!highRisk && staff.hasRole(StaffRole.SUPERVISOR));
    }
}
