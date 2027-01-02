package id.cbs.syariah.approval;

import id.cbs.syariah.security.StaffUser;
import java.util.LinkedHashMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Makes Approval Requests, in the transaction of the module that asks. */
@Service
class ApprovalRequests implements Approvals {

    private final JooqApprovalRequests requests;
    private final ApprovalHandlers handlers;
    private final ApprovalExpiry expiry;
    private final ApprovalContext context;

    ApprovalRequests(JooqApprovalRequests requests, ApprovalHandlers handlers, ApprovalExpiry expiry, ApprovalContext context) {
        this.requests = requests;
        this.handlers = handlers;
        this.expiry = expiry;
        this.context = context;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long request(NewApprovalRequest request, StaffUser maker) {
        context.requireInTheirTenant(maker);
        handlers.require(request.kind());
        var pending = requests.lockPending(request.subjectType(), request.subjectId());
        if (pending.isPresent() && !expiry.expireIfOverdue(pending.get(), maker)) {
            throw new PendingApprovalExistsException();
        }
        var businessDate = context.businessDate();
        // Nothing is inserted when another request for the subject was made since the check.
        long id = requests.insert(request, maker, context.now(), businessDate, expiry.lastDecisionDate(businessDate))
                .orElseThrow(PendingApprovalExistsException::new);
        var asked = new LinkedHashMap<String, Object>();
        asked.put("kind", request.kind());
        asked.put("subjectType", request.subjectType());
        asked.put("subjectId", request.subjectId());
        asked.put("before", request.before());
        asked.put("after", request.after());
        context.audit("APPROVAL_REQUEST_MADE", id, maker, asked);
        return id;
    }
}
