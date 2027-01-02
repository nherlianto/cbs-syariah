package id.cbs.syariah.customer;

import id.cbs.syariah.approval.ApprovalHandler;
import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.security.StaffUser;

/** Applies one {@link CustomerKind}; {@link CustomerConfig} registers one for each. */
class CustomerApprovalHandler implements ApprovalHandler {

    private final CustomerKind kind;
    private final CustomerRegister register;

    CustomerApprovalHandler(CustomerKind kind, CustomerRegister register) {
        this.kind = kind;
        this.register = register;
    }

    @Override
    public String kind() {
        return kind.name();
    }

    @Override
    public boolean mayCheck(StaffUser staff) {
        return kind.mayBeCheckedBy(staff);
    }

    @Override
    public void apply(ApprovalRequest request, StaffUser checker) {
        switch (kind) {
            case CUSTOMER_CREATE, CUSTOMER_CREATE_HIGH_RISK -> register.register(request, checker);
            case CUSTOMER_UPDATE, CUSTOMER_UPDATE_HIGH_RISK -> register.change(request, checker);
        }
    }
}
