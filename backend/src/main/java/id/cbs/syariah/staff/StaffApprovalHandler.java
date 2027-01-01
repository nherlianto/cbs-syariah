package id.cbs.syariah.staff;

import id.cbs.syariah.approval.ApprovalConflictException;
import id.cbs.syariah.approval.ApprovalHandler;
import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.approval.ApprovalUnavailableException;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import org.springframework.dao.DuplicateKeyException;

/** What both staff kinds share: HQ checks them, and the directory's refusals become the approval module's. */
abstract class StaffApprovalHandler implements ApprovalHandler {

    static final String KEYCLOAK_UNAVAILABLE = "KEYCLOAK_UNAVAILABLE";

    @Override
    public final boolean mayCheck(StaffUser staff) {
        return staff.hasRole(StaffRole.HQ);
    }

    @Override
    public final void apply(ApprovalRequest request, StaffUser checker) {
        try {
            applyToDirectory(request, checker);
        } catch (StaffAccountsUnavailableException e) {
            throw new ApprovalUnavailableException(KEYCLOAK_UNAVAILABLE, e);
        } catch (StaffMemberChangedException | StaffMemberNotFoundException | DuplicateStaffMemberException
                | InvalidStaffMemberException e) {
            throw new ApprovalConflictException(e.getMessage());
        } catch (DuplicateKeyException e) {
            // A concurrent change took the username or email between the directory's check and its write.
            var field = StaffErrorHandler.duplicateField(e).orElseThrow(() -> e);
            throw new ApprovalConflictException(new DuplicateStaffMemberException(field).getMessage());
        }
    }

    abstract void applyToDirectory(ApprovalRequest request, StaffUser checker);
}
