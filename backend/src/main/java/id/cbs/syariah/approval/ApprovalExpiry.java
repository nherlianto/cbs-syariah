package id.cbs.syariah.approval;

import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.security.SystemActor;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Expires requests that waited too long. EOD does it when the business date moves. One that EOD left,
 * because someone was deciding it, expires when it is listed, acted on, or stands in the way of a new one.
 */
@Component
class ApprovalExpiry implements ApprovalSweep {

    /** For a tenant with no setting of its own. */
    static final int DEFAULT_BUSINESS_DAYS = 5;

    private static final String EXPIRED = "APPROVAL_REQUEST_EXPIRED";

    private final JooqApprovalRequests requests;
    private final ApprovalContext context;

    ApprovalExpiry(JooqApprovalRequests requests, ApprovalContext context) {
        this.requests = requests;
        this.context = context;
    }

    /** The last business date on which a request made on {@code businessDate} can be decided. */
    LocalDate lastDecisionDate(LocalDate businessDate) {
        return BusinessDays.after(businessDate, requests.findExpiryBusinessDays().orElse(DEFAULT_BUSINESS_DAYS));
    }

    /**
     * Marks a Pending request, whose row the caller has locked, Expired if it is overdue, and says
     * whether it did. Nobody decides an expiry: the audit record names the staff member whose action
     * brought it to light, marked as automatic (issue #5, C2).
     */
    boolean expireIfOverdue(StoredRequest request, StaffUser actor) {
        if (!request.isPending() || !request.isOverdue(context.businessDate())) {
            return false;
        }
        context.audit(EXPIRED, request.id(), actor, expire(request));
        return true;
    }

    /** Marks the request Expired, and returns what its audit record says. */
    private Map<String, Object> expire(StoredRequest request) {
        requests.decide(request.id(), ApprovalStatus.EXPIRED, null, context.now(), null);
        return Map.of("automatic", true, "lastDecisionDate", request.lastDecisionDate());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void expireOverdue(SystemActor actor) {
        context.requireTenant();
        requests.lockOverdue(context.businessDate())
                .forEach(request -> context.audit(EXPIRED, request.id(), actor, expire(request)));
    }

    /** Expires every overdue request this staff member can see. One that is being decided right now is left alone. */
    void expireOverdueVisibleTo(StaffUser actor, List<String> checkableKinds) {
        requests.lockOverdueVisibleTo(actor, checkableKinds, context.businessDate())
                .forEach(request -> expireIfOverdue(request, actor));
    }
}
