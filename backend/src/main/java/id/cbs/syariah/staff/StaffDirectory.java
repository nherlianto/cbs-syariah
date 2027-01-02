package id.cbs.syariah.staff;

import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.branch.Branches;
import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.security.PlatformOperator;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.staff.StaffAccounts.StaffAccount;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates, finds, lists and updates staff directory entries of the acting staff member's tenant.
 * The tenant is never passed in: each transaction is scoped to it, and row-level security keeps
 * every other tenant's entries out of sight. Every call is published as an {@link AuditableAction}
 * on behalf of the acting staff member.
 *
 * <p>Every operation first checks that the transaction has a tenant, and that it is the actor's (for
 * onboarding, the tenant being onboarded), and otherwise throws {@link IllegalStateException}. That
 * is a programming mistake, not a client error, so {@link StaffErrorHandler} does not map it.
 *
 * <p>HQ's creates and updates are applied only once a second HQ Staff Member approves them (ADR 0011):
 * {@link StaffChangeRequests} calls the {@code check} methods when one is asked for, and the approval
 * handlers call {@link #create} and {@link #update}, on behalf of the checker, when it is approved.
 *
 * <p>Creating or updating an entry writes through to the Staff Member's Keycloak user
 * ({@link StaffAccounts}, ADR 0012) as the last step of the transaction, so if Keycloak fails the
 * directory change and its audit record roll back. Usernames carry the tenant's prefix
 * ({@code <tenant>.}), because Keycloak usernames are unique across the shared realm.
 */
@Service
class StaffDirectory {

    static final String SUBJECT_TYPE = "STAFF_MEMBER";
    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_USERNAME_LENGTH = 64;
    /** How many HQ Staff Members the Platform Operator creates for a new tenant: enough for maker-checker. */
    static final int FIRST_HQ_STAFF = 2;

    /** Who acted, for the audit log. A Platform Operator has no branch. */
    private record Actor(String tenantId, String username, String branchCode) {

        static Actor of(StaffUser staff) {
            Objects.requireNonNull(staff, "actor");
            return new Actor(staff.tenantId(), Objects.requireNonNull(staff.username()),
                    Objects.requireNonNull(staff.branchCode()));
        }

        static Actor platformOperator(String tenantId, PlatformOperator operator) {
            return new Actor(tenantId, operator.username(), null);
        }

        boolean isPlatformOperator() {
            return branchCode == null;
        }
    }

    private final StaffMemberRepository repository;
    private final Branches branches;
    private final BusinessDates businessDates;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final StaffAccounts accounts;
    private final CurrentTenant currentTenant;

    StaffDirectory(
            StaffMemberRepository repository,
            Branches branches,
            BusinessDates businessDates,
            ApplicationEventPublisher events,
            Clock clock,
            StaffAccounts accounts,
            CurrentTenant currentTenant) {
        this.repository = repository;
        this.branches = branches;
        this.businessDates = businessDates;
        this.events = events;
        this.clock = clock;
        this.accounts = accounts;
        this.currentTenant = currentTenant;
    }

    /** Refuses what {@link #create} would refuse now, and returns the member with the tenant prefix on the username. */
    @Transactional
    NewStaffMember checkCreate(NewStaffMember member, StaffUser actor) {
        var prefixed = withTenantPrefix(member, actingInTheirTenant(actor).tenantId());
        requireCreatable(prefixed);
        return prefixed;
    }

    /**
     * Adds an {@link StaffStatus#ACTIVE} staff member, creates their Keycloak user, and returns the
     * id. The tenant prefix is added to the username unless it already has it.
     */
    @Transactional
    long create(NewStaffMember member, StaffUser checker, long approvalRequestId) {
        var who = actingInTheirTenant(checker);
        var created = insert(withTenantPrefix(member, who.tenantId()), who, businessDates.today(), approvalRequestId);
        accounts.create(who.tenantId(), List.of(StaffAccount.of(created, Set.of())));
        return created.id();
    }

    /**
     * Adds a new tenant's first two HQ Staff Members, on behalf of the Platform Operator, without
     * approval (ADR 0012). Must run in a transaction scoped to {@code tenantId}
     * ({@code PlatformTenantScope}); the tenant is used for the username prefix and the audit
     * record, and row-level security rejects any write to another tenant.
     *
     * @throws UnknownTenantException when the tenant has not been set up
     * @throws TenantHasHqStaffException once any Keycloak user of the tenant holds the HQ role, other than an
     *     unused one left by an earlier failed attempt at this same onboarding
     */
    @Transactional
    List<StaffMember> createFirstHqStaff(String tenantId, List<NewStaffMember> members, PlatformOperator operator) {
        requireTenant(tenantId);
        Objects.requireNonNull(operator, "operator");
        LocalDate businessDate = businessDates.find().orElseThrow(UnknownTenantException::new);
        if (members.size() != FIRST_HQ_STAFF) {
            throw new InvalidStaffMemberException("members", "must be exactly " + FIRST_HQ_STAFF + " staff members");
        }
        var prefixed = members.stream().map(m -> withTenantPrefix(m, tenantId)).toList();
        if (new HashSet<>(prefixed.stream().map(NewStaffMember::username).toList()).size() != prefixed.size()) {
            throw new InvalidStaffMemberException("members", "usernames must differ");
        }
        if (new HashSet<>(prefixed.stream().map(m -> m.email().toLowerCase(Locale.ROOT)).toList()).size() != prefixed.size()) {
            throw new InvalidStaffMemberException("members", "emails must differ");
        }
        // Serialises onboarding of this tenant until commit, so two requests cannot both pass the check.
        repository.lockHqOnboarding();
        if (accounts.tenantHasHqStaff(tenantId, Set.copyOf(prefixed.stream().map(NewStaffMember::username).toList()))) {
            throw new TenantHasHqStaffException();
        }
        var who = Actor.platformOperator(tenantId, operator);
        var created = new ArrayList<StaffMember>();
        for (var member : prefixed) {
            created.add(insert(member, who, businessDate, null));
        }
        accounts.create(tenantId, created.stream().map(m -> StaffAccount.of(m, Set.of(StaffRole.HQ))).toList());
        return List.copyOf(created);
    }

    private void requireCreatable(NewStaffMember member) {
        requireKnownBranch(member.branchCode());
        if (repository.existsByUsername(member.username())) {
            throw new DuplicateStaffMemberException("username");
        }
        if (repository.findIdByEmailIgnoringCase(member.email()).isPresent()) {
            throw new DuplicateStaffMemberException("email");
        }
    }

    private StaffMember insert(NewStaffMember member, Actor who, LocalDate businessDate, Long approvalRequestId) {
        requireCreatable(member);
        long id = repository.insert(member, StaffStatus.ACTIVE, clock.instant());
        var created = repository.findById(id).orElseThrow(() -> new StaffMemberNotFoundException(id));
        audit("STAFF_MEMBER_CREATED", String.valueOf(id), who, businessDate, null, StaffValues.of(created),
                approvalRequestId);
        return created;
    }

    // Reads are not read-only transactions: their audit record is written in the same transaction.

    @Transactional
    StaffMember find(long id, StaffUser actor) {
        var who = actingInTheirTenant(actor);
        var member = repository.findById(id).orElseThrow(() -> new StaffMemberNotFoundException(id));
        audit("STAFF_MEMBER_VIEWED", String.valueOf(id), who, businessDates.today(), null, null, null);
        return member;
    }

    @Transactional
    StaffPage list(Optional<StaffStatus> status, int page, int size, StaffUser actor) {
        var who = actingInTheirTenant(actor);
        if (page < 0) {
            throw new InvalidStaffMemberException("page", "must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidStaffMemberException("size", "must be between 1 and " + MAX_PAGE_SIZE);
        }
        var result = repository.findPage(status, page, size);
        audit("STAFF_MEMBER_LISTED", null, who, businessDates.today(), null, null, null);
        return result;
    }

    /** Refuses what {@link #update} would refuse now, and returns the current entry. */
    @Transactional
    StaffMember checkUpdate(long id, StaffMemberChanges changes, StaffUser actor) {
        var who = actingInTheirTenant(actor);
        var current = repository.findById(id).orElseThrow(() -> new StaffMemberNotFoundException(id));
        requireUpdatable(current, changes, who);
        return current;
    }

    /**
     * Changes full name, email and branch, here and on the Keycloak user; a new branch also ends
     * the Staff Member's Keycloak sessions. The username, tenant and status are left as they are.
     *
     * @param expected the entry as it was when the change was asked for
     * @throws StaffMemberChangedException when the entry has changed since
     */
    @Transactional
    StaffMember update(StaffMember expected, StaffMemberChanges changes, StaffUser checker, long approvalRequestId) {
        var who = actingInTheirTenant(checker);
        long id = expected.id();
        var current = repository.findByIdForUpdate(id).orElseThrow(() -> new StaffMemberNotFoundException(id));
        if (!current.equals(expected)) {
            throw new StaffMemberChangedException();
        }
        requireUpdatable(current, changes, who);
        repository.update(id, changes.fullName(), changes.email(), changes.branchCode(), clock.instant());
        var updated = repository.findById(id).orElseThrow(() -> new StaffMemberNotFoundException(id));
        audit("STAFF_MEMBER_UPDATED", String.valueOf(id), who, businessDates.today(), StaffValues.of(current),
                StaffValues.of(updated), approvalRequestId);
        try {
            accounts.update(who.tenantId(), StaffAccount.of(updated, Set.of()),
                    !current.branchCode().equals(updated.branchCode()));
        } catch (StaffAccountNotFoundException e) {
            // No Keycloak user of this tenant has the username: answered as if the entry did not exist.
            throw new StaffMemberNotFoundException(id);
        }
        return updated;
    }

    private void requireUpdatable(StaffMember current, StaffMemberChanges changes, Actor who) {
        if (changes.username() != null
                && !prefixed(changes.username(), who.tenantId()).equals(current.username())) {
            throw new InvalidStaffMemberException("username", "cannot be changed");
        }
        requireKnownBranch(changes.branchCode());
        var emailOwner = repository.findIdByEmailIgnoringCase(changes.email());
        if (emailOwner.isPresent() && emailOwner.get() != current.id()) {
            throw new DuplicateStaffMemberException("email");
        }
    }

    /** The acting staff member; fails unless the transaction belongs to their tenant. */
    private Actor actingInTheirTenant(StaffUser actor) {
        var transactionTenant = currentTenant.require();
        var who = Actor.of(actor);
        requireSameTenant(who.tenantId(), transactionTenant);
        return who;
    }

    private void requireTenant(String tenantId) {
        requireSameTenant(tenantId, currentTenant.require());
    }

    private static void requireSameTenant(String expected, String transactionTenant) {
        if (!transactionTenant.equals(expected)) {
            throw new IllegalStateException("Acting for tenant " + expected
                    + " in a transaction of tenant " + transactionTenant);
        }
    }

    /** The username with the tenant's prefix, which it keeps if it already has it. */
    static String prefixed(String username, String tenantId) {
        var prefix = tenantId + ".";
        return username.startsWith(prefix) ? username : prefix + username;
    }

    private static NewStaffMember withTenantPrefix(NewStaffMember member, String tenantId) {
        var username = prefixed(member.username(), tenantId);
        if (username.equals(tenantId + ".")) {
            throw new InvalidStaffMemberException("username", "must have a name after the tenant prefix");
        }
        if (username.length() > MAX_USERNAME_LENGTH) {
            throw new InvalidStaffMemberException("username",
                    "must be at most " + MAX_USERNAME_LENGTH + " characters including the tenant prefix");
        }
        return new NewStaffMember(username, member.fullName(), member.email(), member.branchCode());
    }

    private void requireKnownBranch(String branchCode) {
        if (!branches.exists(branchCode)) {
            throw new InvalidStaffMemberException("branchCode", "unknown branch");
        }
    }

    /** Published in the caller's transaction; the audit module saves it there or fails the action. */
    private void audit(String action, String subjectId, Actor who, LocalDate businessDate,
            Map<String, Object> before, Map<String, Object> after, Long approvalRequestId) {
        if (who.isPlatformOperator()) {
            events.publishEvent(AuditableAction.byPlatformOperator(action, SUBJECT_TYPE, subjectId, who.tenantId(),
                    who.username(), businessDate, clock.instant(), before, after));
            return;
        }
        events.publishEvent(new AuditableAction(
                action, SUBJECT_TYPE, subjectId, who.tenantId(), who.username(), who.branchCode(),
                businessDate, clock.instant(), before, after, approvalRequestId));
    }
}
