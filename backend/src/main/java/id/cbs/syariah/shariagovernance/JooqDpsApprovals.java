package id.cbs.syariah.shariagovernance;

import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import org.jooq.DSLContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Keeps the approvals in {@code dps_approval}, where row-level security limits them to the current tenant. */
@Repository
class JooqDpsApprovals implements DpsApprovals {

    private final DSLContext dsl;
    private final CurrentTenant currentTenant;
    private final BusinessDates businessDates;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    JooqDpsApprovals(DSLContext dsl, CurrentTenant currentTenant, BusinessDates businessDates, ApplicationEventPublisher events,
            Clock clock) {
        this.dsl = dsl;
        this.currentTenant = currentTenant;
        this.businessDates = businessDates;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long record(NewDpsApproval approval, StaffUser member) {
        if (!currentTenant.require().equals(member.tenantId())) {
            throw new IllegalStateException("A DPS member approves only for their own tenant");
        }
        if (!member.hasRole(StaffRole.DPS)) {
            throw new IllegalStateException("Only a DPS member can give a DPS approval");
        }
        var today = businessDates.today();
        var now = clock.instant();
        long id = dsl.fetchSingle("insert into dps_approval (subject_type, subject_id, fatwa, opinion_number, opinion_date, approved_by,"
                        + " business_date, approval_request_id, recorded_at) values (?, ?, ?, ?, ?, ?, ?, ?, cast(? as timestamptz)) returning id",
                approval.subjectType(), approval.subjectId(), approval.fatwa(), approval.opinionNumber(), approval.opinionDate(),
                member.username(), today, approval.approvalRequestId(), OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
                .get(0, Long.class);
        events.publishEvent(new AuditableAction("DPS_APPROVAL_RECORDED", approval.subjectType(), approval.subjectId(), member.tenantId(),
                member.username(), member.branchCode(), today, now, null,
                Map.of("fatwa", approval.fatwa(), "opinionNumber", approval.opinionNumber(), "opinionDate", approval.opinionDate()),
                approval.approvalRequestId()));
        return id;
    }

    @Override
    @Transactional
    public Optional<DpsApproval> find(long id) {
        currentTenant.require();
        return dsl.fetchOptional("select id, subject_type, subject_id, fatwa, opinion_number, opinion_date, approved_by, business_date,"
                        + " approval_request_id from dps_approval where id = ?", id)
                .map(r -> new DpsApproval(r.get("id", Long.class), r.get("subject_type", String.class), r.get("subject_id", String.class),
                        r.get("fatwa", String.class), r.get("opinion_number", String.class), r.get("opinion_date", LocalDate.class),
                        r.get("approved_by", String.class), r.get("business_date", LocalDate.class),
                        r.get("approval_request_id", Long.class)));
    }
}
