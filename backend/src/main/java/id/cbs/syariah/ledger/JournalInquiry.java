package id.cbs.syariah.ledger;

import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Journal inquiry for the acting staff member's tenant. HQ and ACCOUNTING see every line; other
 * staff see only the lines of their own branch, and not at all a journal without one. Each inquiry is
 * published as an {@link AuditableAction}, after the read, in the read's transaction.
 */
@Service
class JournalInquiry {

    static final String SUBJECT_TYPE = "JOURNAL";
    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_GL_ACCOUNT_LENGTH = 20;

    private final JooqJournalQueries queries;
    private final BusinessDates businessDates;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final CurrentTenant currentTenant;

    JournalInquiry(JooqJournalQueries queries, BusinessDates businessDates, ApplicationEventPublisher events, Clock clock,
            CurrentTenant currentTenant) {
        this.queries = queries;
        this.businessDates = businessDates;
        this.events = events;
        this.clock = clock;
        this.currentTenant = currentTenant;
    }

    // Not read-only transactions: the audit record of the read is written in the same transaction.

    @Transactional
    JournalPage list(JournalQuery query, int page, int size, StaffUser actor) {
        currentTenant.require();
        Objects.requireNonNull(actor, "actor");
        if (query.from() != null && query.to() != null && query.from().isAfter(query.to())) {
            throw new InvalidJournalQueryException("to", "must not be before from");
        }
        // Longer values match nothing (the columns are this long), and would bloat this read's audit record.
        if (query.reference() != null && query.reference().length() > Posting.MAX_TEXT_LENGTH) {
            throw new InvalidJournalQueryException("reference", "must be at most " + Posting.MAX_TEXT_LENGTH + " characters");
        }
        if (query.glAccount() != null && query.glAccount().length() > MAX_GL_ACCOUNT_LENGTH) {
            throw new InvalidJournalQueryException("glAccount", "must be at most " + MAX_GL_ACCOUNT_LENGTH + " characters");
        }
        requireDatabaseDate(query.from(), "from");
        requireDatabaseDate(query.to(), "to");
        requireNoControlCharacters(query.reference(), "reference");
        requireNoControlCharacters(query.glAccount(), "glAccount");
        if (page < 0) {
            throw new InvalidJournalQueryException("page", "must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidJournalQueryException("size", "must be between 1 and " + MAX_PAGE_SIZE);
        }
        var result = queries.findPage(query, visibleBranch(actor), page, size);
        audit("JOURNAL_LISTED", null, actor, query.asAuditValues(page, size));
        return result;
    }

    /** ISO dates may have years of more than four digits, which PostgreSQL may not hold. */
    private static void requireDatabaseDate(LocalDate date, String name) {
        if (date != null && (date.getYear() < 1 || date.getYear() > 9999)) {
            throw new InvalidJournalQueryException(name, "must have a year between 1 and 9999");
        }
    }

    /** PostgreSQL text cannot hold a NUL, so one in a filter would fail in the query instead of as a bad filter. */
    private static void requireNoControlCharacters(String value, String name) {
        if (value != null && value.chars().anyMatch(Character::isISOControl)) {
            throw new InvalidJournalQueryException(name, "must not contain control characters");
        }
    }

    /**
     * The journal as the staff member may see it, or empty when it does not exist or has no line they
     * may see. Both are audited, so that probing for other branches' journals leaves a trace.
     */
    @Transactional
    Optional<JournalView> find(long number, StaffUser actor) {
        currentTenant.require();
        Objects.requireNonNull(actor, "actor");
        var journal = queries.find(number, visibleBranch(actor));
        audit(journal.isPresent() ? "JOURNAL_VIEWED" : "JOURNAL_VIEW_NOT_FOUND", String.valueOf(number), actor, null);
        return journal;
    }

    /** The only branch whose lines the staff member may see, or {@code null} for the whole tenant. */
    static String visibleBranch(StaffUser staff) {
        return staff.hasRole(StaffRole.HQ) || staff.hasRole(StaffRole.ACCOUNTING) ? null : staff.branchCode();
    }

    private void audit(String action, String subjectId, StaffUser actor, Map<String, Object> criteria) {
        events.publishEvent(new AuditableAction(action, SUBJECT_TYPE, subjectId, actor.tenantId(), actor.username(),
                actor.branchCode(), businessDates.today(), clock.instant(), null, criteria, null));
    }
}
