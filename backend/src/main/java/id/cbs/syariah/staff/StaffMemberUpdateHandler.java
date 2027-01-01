package id.cbs.syariah.staff;

import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.security.StaffUser;
import org.springframework.stereotype.Component;

/** Applies an approved change of a Staff Member's name, email or branch to the directory and Keycloak. */
@Component
class StaffMemberUpdateHandler extends StaffApprovalHandler {

    static final String KIND = "STAFF_MEMBER_UPDATE";

    private final StaffDirectory directory;

    StaffMemberUpdateHandler(StaffDirectory directory) {
        this.directory = directory;
    }

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    void applyToDirectory(ApprovalRequest request, StaffUser checker) {
        directory.update(StaffValues.toStaffMember(request.before()), StaffValues.toChanges(request.after()), checker, request.id());
    }
}
