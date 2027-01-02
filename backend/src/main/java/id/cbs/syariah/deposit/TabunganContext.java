package id.cbs.syariah.deposit;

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

/** What every operation on accounts and products needs: the tenant check, the dates, and the audit log. */
@Component
class TabunganContext {

    static final String PRODUCT_SUBJECT = "TABUNGAN_PRODUCT";
    static final String ACCOUNT_SUBJECT = "TABUNGAN";

    private final CurrentTenant currentTenant;
    private final BusinessDates businessDates;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    TabunganContext(CurrentTenant currentTenant, BusinessDates businessDates, Clock clock, ApplicationEventPublisher events) {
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

    LocalDate businessDate() {
        return businessDates.today();
    }

    Instant now() {
        return clock.instant();
    }

    /** Published in the caller's transaction; the audit module saves it there or fails the action. */
    void audit(String action, String subjectType, String subjectId, StaffUser actor, Map<String, Object> before, Map<String, Object> after,
            Long approvalRequestId) {
        events.publishEvent(new AuditableAction(action, subjectType, subjectId, actor.tenantId(), actor.username(), actor.branchCode(),
                businessDate(), now(), before, after, approvalRequestId));
    }
}
