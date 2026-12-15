package id.cbs.syariah.staff;

import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.branch.Branches;
import id.cbs.syariah.eod.BusinessDates;
import id.cbs.syariah.security.StaffUser;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates, finds, lists and updates staff directory entries of the acting staff member's tenant.
 * The tenant is never passed in: each transaction is scoped to it, and row-level security keeps
 * every other tenant's entries out of sight. Every call is published as an {@link AuditableAction}
 * on behalf of the acting staff member.
 */
@Service
class StaffDirectory {

    static final String SUBJECT_TYPE = "STAFF_MEMBER";
    static final int MAX_PAGE_SIZE = 100;

    private final StaffMemberRepository repository;
    private final Branches branches;
    private final BusinessDates businessDates;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    StaffDirectory(
            StaffMemberRepository repository,
            Branches branches,
            BusinessDates businessDates,
            ApplicationEventPublisher events,
            Clock clock) {
        this.repository = repository;
        this.branches = branches;
        this.businessDates = businessDates;
        this.events = events;
        this.clock = clock;
    }

    /** Adds an {@link StaffStatus#ACTIVE} staff member and returns its id. */
    @Transactional
    long create(NewStaffMember member, StaffUser actor) {
        requireKnownBranch(member.branchCode());
        if (repository.existsByUsername(member.username())) {
            throw new DuplicateStaffMemberException("username");
        }
        if (repository.findIdByEmailIgnoringCase(member.email()).isPresent()) {
            throw new DuplicateStaffMemberException("email");
        }
        long id = repository.insert(member, StaffStatus.ACTIVE, clock.instant());
        var created = repository.findById(id).orElseThrow(() -> new StaffMemberNotFoundException(id));
        audit("STAFF_MEMBER_CREATED", String.valueOf(id), actor, null, auditValues(created));
        return id;
    }

    // Reads are not read-only transactions: their audit record is written in the same transaction.

    @Transactional
    StaffMember find(long id, StaffUser actor) {
        var member = repository.findById(id).orElseThrow(() -> new StaffMemberNotFoundException(id));
        audit("STAFF_MEMBER_VIEWED", String.valueOf(id), actor, null, null);
        return member;
    }

    @Transactional
    StaffPage list(Optional<StaffStatus> status, int page, int size, StaffUser actor) {
        if (page < 0) {
            throw new InvalidStaffMemberException("page", "must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidStaffMemberException("size", "must be between 1 and " + MAX_PAGE_SIZE);
        }
        var result = repository.findPage(status, page, size);
        audit("STAFF_MEMBER_LISTED", null, actor, null, null);
        return result;
    }

    /** Changes full name, email and branch. The username and status are left as they are. */
    @Transactional
    StaffMember update(long id, StaffMemberChanges changes, StaffUser actor) {
        var current = repository.findById(id).orElseThrow(() -> new StaffMemberNotFoundException(id));
        if (changes.username() != null && !changes.username().equals(current.username())) {
            throw new InvalidStaffMemberException("username", "cannot be changed");
        }
        requireKnownBranch(changes.branchCode());
        var emailOwner = repository.findIdByEmailIgnoringCase(changes.email());
        if (emailOwner.isPresent() && emailOwner.get() != id) {
            throw new DuplicateStaffMemberException("email");
        }
        repository.update(id, changes.fullName(), changes.email(), changes.branchCode(), clock.instant());
        var updated = repository.findById(id).orElseThrow(() -> new StaffMemberNotFoundException(id));
        audit("STAFF_MEMBER_UPDATED", String.valueOf(id), actor, auditValues(current), auditValues(updated));
        return updated;
    }

    private void requireKnownBranch(String branchCode) {
        if (!branches.exists(branchCode)) {
            throw new InvalidStaffMemberException("branchCode", "unknown branch");
        }
    }

    /** Published in the caller's transaction; the audit module saves it there or fails the action. */
    private void audit(String action, String subjectId, StaffUser actor, Map<String, Object> before,
            Map<String, Object> after) {
        Objects.requireNonNull(actor, "actor");
        events.publishEvent(new AuditableAction(
                action, SUBJECT_TYPE, subjectId, actor.tenantId(), actor.username(), actor.branchCode(),
                businessDates.today(), clock.instant(), before, after, null));
    }

    /** Every field of the entry; the directory holds no passwords or other secrets. */
    private static Map<String, Object> auditValues(StaffMember member) {
        var values = new LinkedHashMap<String, Object>();
        values.put("id", member.id());
        values.put("username", member.username());
        values.put("fullName", member.fullName());
        values.put("email", member.email());
        values.put("branchCode", member.branchCode());
        values.put("status", member.status().name());
        return values;
    }
}
