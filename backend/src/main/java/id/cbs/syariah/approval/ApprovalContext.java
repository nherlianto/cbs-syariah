package id.cbs.syariah.approval;

import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.security.SystemActor;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** What every operation on Approval Requests needs: the tenant check, the dates, and the audit log. */
@Component
class ApprovalContext {

    static final String SUBJECT_TYPE = "APPROVAL_REQUEST";

    private final CurrentTenant currentTenant;
    private final BusinessDates businessDates;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    ApprovalContext(CurrentTenant currentTenant, BusinessDates businessDates, Clock clock, ApplicationEventPublisher events) {
        this.currentTenant = currentTenant;
        this.businessDates = businessDates;
        this.clock = clock;
        this.events = events;
    }

    /** Fails unless the transaction has a tenant and it is this staff member's. */
    void requireInTheirTenant(StaffUser actor) {
        var tenant = currentTenant.require();
        Objects.requireNonNull(actor, "actor");
        if (!tenant.equals(actor.tenantId())) {
            throw new IllegalStateException("Acting for tenant " + actor.tenantId() + " in a transaction of tenant " + tenant);
        }
    }

    String requireTenant() {
        return currentTenant.require();
    }

    LocalDate businessDate() {
        return businessDates.today();
    }

    Instant now() {
        return clock.instant();
    }

    /** Published in the caller's transaction; the audit module saves it there or fails the action. */
    void audit(String action, Long requestId, StaffUser actor, Map<String, Object> after) {
        events.publishEvent(new AuditableAction(action, SUBJECT_TYPE, requestId == null ? null : String.valueOf(requestId),
                actor.tenantId(), actor.username(), actor.branchCode(), businessDate(), now(), null, after, requestId));
    }

    /** As above, for what happens to a request with no staff member acting. */
    void audit(String action, long requestId, SystemActor actor, Map<String, Object> after) {
        events.publishEvent(AuditableAction.bySystem(actor, action, SUBJECT_TYPE, String.valueOf(requestId), requireTenant(),
                businessDate(), now(), after, requestId));
    }
}
