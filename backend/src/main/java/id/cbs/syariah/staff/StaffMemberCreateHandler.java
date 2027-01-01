package id.cbs.syariah.staff;

import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.security.StaffUser;
import org.springframework.stereotype.Component;

/** Adds an approved new Staff Member to the directory and Keycloak. */
@Component
class StaffMemberCreateHandler extends StaffApprovalHandler {

    static final String KIND = "STAFF_MEMBER_CREATE";

    private final StaffDirectory directory;

    StaffMemberCreateHandler(StaffDirectory directory) {
        this.directory = directory;
    }

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    void applyToDirectory(ApprovalRequest request, StaffUser checker) {
        directory.create(StaffValues.toNewStaffMember(request.after()), checker, request.id());
    }
}
