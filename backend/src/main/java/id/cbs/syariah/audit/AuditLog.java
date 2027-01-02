package id.cbs.syariah.audit;

import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.security.StaffUser;
import java.time.Clock;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the acting staff member's tenant's audit log. Row-level security keeps every other tenant's
 * records out of sight. Each read is itself audited, after the query, so a listing never includes
 * its own record.
 */
@Service
class AuditLog {

    static final String SUBJECT_TYPE = "AUDIT_LOG";
    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_SUBJECT_LENGTH = 64;

    private final JooqAuditRecords records;
    private final BusinessDates businessDates;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    AuditLog(JooqAuditRecords records, BusinessDates businessDates, ApplicationEventPublisher events, Clock clock) {
        this.records = records;
        this.businessDates = businessDates;
        this.events = events;
        this.clock = clock;
    }

    /** Not read-only: the audit record of the read is written in this transaction. */
    @Transactional
    AuditPage list(AuditQuery query, int page, int size, StaffUser actor) {
        Objects.requireNonNull(actor, "actor");
        if (query.subjectId() != null && query.subjectType() == null) {
            throw new InvalidAuditQueryException("subjectType", "is required with subjectId");
        }
        // Longer values match no record (the columns are varchar(64)), and would bloat this read's own record.
        if (query.subjectType() != null && query.subjectType().length() > MAX_SUBJECT_LENGTH) {
            throw new InvalidAuditQueryException("subjectType", "must be at most " + MAX_SUBJECT_LENGTH + " characters");
        }
        if (query.subjectId() != null && query.subjectId().length() > MAX_SUBJECT_LENGTH) {
            throw new InvalidAuditQueryException("subjectId", "must be at most " + MAX_SUBJECT_LENGTH + " characters");
        }
        if (query.from() != null && query.to() != null && query.from().isAfter(query.to())) {
            throw new InvalidAuditQueryException("to", "must not be before from");
        }
        if (page < 0) {
            throw new InvalidAuditQueryException("page", "must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidAuditQueryException("size", "must be between 1 and " + MAX_PAGE_SIZE);
        }
        var result = records.findPage(query, page, size);
        events.publishEvent(new AuditableAction(
                "AUDIT_LOG_LISTED", SUBJECT_TYPE, null, actor.tenantId(), actor.username(), actor.branchCode(),
                businessDates.today(), clock.instant(), null, query.asAuditValues(page, size), null));
        return result;
    }
}
