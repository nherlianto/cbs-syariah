package id.cbs.syariah.deposit;

import id.cbs.syariah.approval.ApprovalHandler;
import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.security.StaffUser;
import java.util.function.BiConsumer;

/** Applies one {@link TabunganKind}; {@link TabunganConfig} registers one for each. */
class TabunganApprovalHandler implements ApprovalHandler {

    private final TabunganKind kind;
    private final BiConsumer<ApprovalRequest, StaffUser> change;

    TabunganApprovalHandler(TabunganKind kind, BiConsumer<ApprovalRequest, StaffUser> change) {
        this.kind = kind;
        this.change = change;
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
        change.accept(request, checker);
    }
}
