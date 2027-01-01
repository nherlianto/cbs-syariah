package id.cbs.syariah.staff;

import id.cbs.syariah.approval.Approvals;
import id.cbs.syariah.approval.NewApprovalRequest;
import id.cbs.syariah.security.StaffUser;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns HQ's changes to the staff directory into Approval Requests (ADR 0011). A request is refused
 * for the same reasons the change itself would be, so a checker sees only changes that were valid
 * when they were asked for. Its subject is the username, since a new Staff Member has no id yet.
 * Staff may ask for a change to their own entry; someone else then has to approve it.
 */
@Service
class StaffChangeRequests {

    private final StaffDirectory directory;
    private final Approvals approvals;

    StaffChangeRequests(StaffDirectory directory, Approvals approvals) {
        this.directory = directory;
        this.approvals = approvals;
    }

    /** Asks for a new Staff Member; returns the Approval Request's id. */
    @Transactional
    long requestCreate(NewStaffMember member, StaffUser maker) {
        var checked = directory.checkCreate(member, maker);
        return request(StaffMemberCreateHandler.KIND, checked.username(), null, StaffValues.of(checked), maker);
    }

    /** Asks for a change of name, email and branch; returns the Approval Request's id. */
    @Transactional
    long requestUpdate(long id, StaffMemberChanges changes, StaffUser maker) {
        var current = directory.checkUpdate(id, changes, maker);
        return request(StaffMemberUpdateHandler.KIND, current.username(), StaffValues.of(current),
                StaffValues.of(current.with(changes)), maker);
    }

    private long request(String kind, String username, Map<String, Object> before, Map<String, Object> after, StaffUser maker) {
        return approvals.request(
                new NewApprovalRequest(kind, StaffDirectory.SUBJECT_TYPE, username, username, before, after), maker);
    }
}
