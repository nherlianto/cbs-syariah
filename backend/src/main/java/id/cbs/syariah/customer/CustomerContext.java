package id.cbs.syariah.customer;

import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.security.StaffUser;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** What every operation on customers needs: the tenant check, the dates, and the audit log. */
@Component
class CustomerContext {

    static final String SUBJECT_TYPE = "CUSTOMER";

    private final CurrentTenant currentTenant;
    private final BusinessDates businessDates;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    CustomerContext(CurrentTenant currentTenant, BusinessDates businessDates, Clock clock, ApplicationEventPublisher events) {
        this.currentTenant = currentTenant;
        this.businessDates = businessDates;
        this.clock = clock;
        this.events = events;
    }

    void requireTenant() {
        currentTenant.require();
    }

    /** Fails unless the transaction has a tenant and it is this staff member's. */
    void requireInTheirTenant(StaffUser actor) {
        var tenant = currentTenant.require();
        Objects.requireNonNull(actor, "actor");
        if (!tenant.equals(actor.tenantId())) {
            throw new IllegalStateException("Acting for tenant " + actor.tenantId() + " in a transaction of tenant " + tenant);
        }
    }

    /** Who asked for and approved a change, as the risk level history records it. */
    JooqCustomers.Approved approved(ApprovalRequest request, StaffUser checker) {
        return new JooqCustomers.Approved(request.id(), request.maker(), checker.username(), businessDate(), now());
    }

    LocalDate businessDate() {
        return businessDates.today();
    }

    Instant now() {
        return clock.instant();
    }

    /** Published in the caller's transaction; the audit module saves it there or fails the action. */
    void audit(String action, String cifNumber, StaffUser actor, Map<String, Object> before, Map<String, Object> after,
            Long approvalRequestId) {
        events.publishEvent(new AuditableAction(action, SUBJECT_TYPE, cifNumber, actor.tenantId(), actor.username(),
                actor.branchCode(), businessDate(), now(), before, after, approvalRequestId));
    }
}
