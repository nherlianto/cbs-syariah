package id.cbs.syariah.approval;

import id.cbs.syariah.security.StaffUser;
import java.util.LinkedHashMap;
import org.springframework.dao.DuplicateKeyException;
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
        long id;
        try {
            id = requests.insert(request, maker, context.now(), businessDate, expiry.lastDecisionDate(businessDate));
        } catch (DuplicateKeyException e) {
            // Another request for the subject was made between the check and the insert.
            throw new PendingApprovalExistsException();
        }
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
