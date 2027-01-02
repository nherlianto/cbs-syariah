package id.cbs.syariah.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.branch.Branches;
import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;

/** Staff directory rules (issue #2), with in-memory collaborators. Test data is synthetic. */
class StaffDirectoryTests {

    // The business date differs from the clock's date, so using the wall clock for "today" fails.
    static final LocalDate BUSINESS_DATE = LocalDate.of(2026, 11, 18);
    static final Instant NOW = Instant.parse("2026-11-20T03:00:00Z");
    // The actor's branch differs from the members' branch (001), so auditing the wrong branch fails.
    static final StaffUser HQ_ADMIN = new StaffUser("hq.uji", "HQ Uji", "ujia", "002", Set.of(StaffRole.HQ));

    static final long APPROVAL = 7;

    InMemoryStaffMembers repository;
    List<Object> events;
    InMemoryStaffAccounts accounts;
    Optional<LocalDate> businessDate;
    StaffDirectory directory;

    @BeforeEach
    void setUp() {
        repository = new InMemoryStaffMembers();
        events = new ArrayList<>();
        accounts = new InMemoryStaffAccounts();
        businessDate = Optional.of(BUSINESS_DATE);
        directory = new StaffDirectory(
                repository,
                code -> Set.of("001", "002").contains(code),
                () -> businessDate,
                events::add,
                Clock.fixed(NOW, ZoneId.of("Asia/Jakarta")),
                accounts,
                () -> "ujia");
    }

    static NewStaffMember newMember(String username, String email) {
        return new NewStaffMember(username, "Staf Uji", email, "001");
    }

    /** A change as HQ asks for it and as it is then applied: the check, then the update it allows. */
    StaffMember update(long id, StaffMemberChanges changes, StaffUser actor) {
        return directory.update(directory.checkUpdate(id, changes, actor), changes, actor, APPROVAL);
    }

    // AC1

    @Test
    void createdStaffMembersAreActive() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        var member = directory.find(id, HQ_ADMIN);
        assertThat(member.username()).isEqualTo("ujia.staf.uji01");
        assertThat(member.fullName()).isEqualTo("Staf Uji");
        assertThat(member.email()).isEqualTo("uji01@contoh.test");
        assertThat(member.branchCode()).isEqualTo("001");
        assertThat(member.status()).isEqualTo(StaffStatus.ACTIVE);
    }

    @Test
    void creatingAStaffMemberIsAudited() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        assertThat(events).containsExactly(new AuditableAction(
                "STAFF_MEMBER_CREATED", "STAFF_MEMBER", String.valueOf(id), "ujia", "hq.uji", "002", BUSINESS_DATE, NOW,
                null,
                Map.of("id", id, "username", "ujia.staf.uji01", "fullName", "Staf Uji", "email", "uji01@contoh.test",
                        "branchCode", "001", "status", "ACTIVE"),
                APPROVAL));
    }

    @Test
    void updatingAStaffMemberAuditsItBeforeAndAfter() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);
        events.clear();

        update(id, new StaffMemberChanges(null, "Nama Baru", "baru@contoh.test", "002"), HQ_ADMIN);

        assertThat(events).singleElement().isInstanceOfSatisfying(AuditableAction.class, a -> {
            assertThat(a.action()).isEqualTo("STAFF_MEMBER_UPDATED");
            assertThat(a.before()).containsEntry("fullName", "Staf Uji").containsEntry("email", "uji01@contoh.test")
                    .containsEntry("branchCode", "001");
            assertThat(a.after()).containsEntry("fullName", "Nama Baru").containsEntry("email", "baru@contoh.test")
                    .containsEntry("branchCode", "002").containsEntry("username", "ujia.staf.uji01");
            assertThat(a.approvalRequestId()).isEqualTo(APPROVAL);
        });
    }

    @Test
    void viewingAndListingAuditNoBeforeOrAfter() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);
        events.clear();

        directory.find(id, HQ_ADMIN);
        directory.list(Optional.empty(), 0, 10, HQ_ADMIN);

        assertThat(events).hasSize(2).allSatisfy(e -> assertThat(e).isInstanceOfSatisfying(AuditableAction.class, a -> {
            assertThat(a.before()).isNull();
            assertThat(a.after()).isNull();
        }));
        var viewed = (AuditableAction) events.get(0);
        var listed = (AuditableAction) events.get(1);
        assertThat(viewed.action()).isEqualTo("STAFF_MEMBER_VIEWED");
        assertThat(viewed.subjectId()).isEqualTo(String.valueOf(id));
        assertThat(listed.action()).isEqualTo("STAFF_MEMBER_LISTED");
        assertThat(listed.subjectId()).isNull();
    }

    // AC2

    @Test
    void usernamesAreUnique() {
        directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        assertThatThrownBy(() -> directory.create(newMember("staf.uji01", "lain@contoh.test"), HQ_ADMIN, APPROVAL))
                .isInstanceOfSatisfying(DuplicateStaffMemberException.class,
                        e -> assertThat(e.field()).isEqualTo("username"));
    }

    @Test
    void emailsAreUniqueIgnoringCase() {
        directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        assertThatThrownBy(() -> directory.create(newMember("staf.uji02", "UJI01@Contoh.Test"), HQ_ADMIN, APPROVAL))
                .isInstanceOfSatisfying(DuplicateStaffMemberException.class,
                        e -> assertThat(e.field()).isEqualTo("email"));
    }

    @Test
    void updatingToAnotherStaffMembersEmailIsADuplicate() {
        directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);
        long second = directory.create(newMember("staf.uji02", "uji02@contoh.test"), HQ_ADMIN, APPROVAL);

        assertThatThrownBy(() -> update(second,
                        new StaffMemberChanges(null, "Staf Uji", "uji01@contoh.test", "001"), HQ_ADMIN))
                .isInstanceOfSatisfying(DuplicateStaffMemberException.class,
                        e -> assertThat(e.field()).isEqualTo("email"));
    }

    @Test
    void keepingYourOwnEmailOnUpdateIsNotADuplicate() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        var updated = update(id, new StaffMemberChanges(null, "Nama Baru", "UJI01@contoh.test", "001"), HQ_ADMIN);

        assertThat(updated.fullName()).isEqualTo("Nama Baru");
    }

    // AC3

    @Test
    void unknownBranchIsRejectedOnCreate() {
        var request = new NewStaffMember("staf.uji01", "Staf Uji", "uji01@contoh.test", "999");

        assertThatThrownBy(() -> directory.create(request, HQ_ADMIN, APPROVAL))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class,
                        e -> assertThat(e.fieldErrors()).containsOnlyKeys("branchCode"));
        assertThat(repository.rows).isEmpty();
    }

    @Test
    void unknownBranchIsRejectedOnUpdate() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        assertThatThrownBy(() -> update(id,
                        new StaffMemberChanges(null, "Staf Uji", "uji01@contoh.test", "999"), HQ_ADMIN))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class,
                        e -> assertThat(e.fieldErrors()).containsOnlyKeys("branchCode"));
    }

    // AC4

    @Test
    void listingPagesAndFiltersByStatus() {
        for (int i = 1; i <= 5; i++) {
            directory.create(newMember("staf.uji0" + i, "uji0" + i + "@contoh.test"), HQ_ADMIN, APPROVAL);
        }
        repository.setStatus(2, StaffStatus.INACTIVE);
        repository.setStatus(4, StaffStatus.INACTIVE);

        var firstActive = directory.list(Optional.of(StaffStatus.ACTIVE), 0, 2, HQ_ADMIN);
        assertThat(firstActive.content()).extracting(StaffMember::username)
                .containsExactly("ujia.staf.uji01", "ujia.staf.uji03");
        assertThat(firstActive.totalElements()).isEqualTo(3);

        var secondActive = directory.list(Optional.of(StaffStatus.ACTIVE), 1, 2, HQ_ADMIN);
        assertThat(secondActive.content()).extracting(StaffMember::username).containsExactly("ujia.staf.uji05");

        var all = directory.list(Optional.empty(), 0, 10, HQ_ADMIN);
        assertThat(all.totalElements()).isEqualTo(5);
    }

    @Test
    void invalidPagingIsRejectedAsInvalidNotAsAServerError() {
        assertThatThrownBy(() -> directory.list(Optional.empty(), -1, 10, HQ_ADMIN))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class,
                        e -> assertThat(e.fieldErrors()).containsOnlyKeys("page"));
        assertThatThrownBy(() -> directory.list(Optional.empty(), 0, 0, HQ_ADMIN))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class,
                        e -> assertThat(e.fieldErrors()).containsOnlyKeys("size"));
        assertThatThrownBy(() -> directory.list(Optional.empty(), 0, 101, HQ_ADMIN))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class,
                        e -> assertThat(e.fieldErrors()).containsOnlyKeys("size"));
    }

    // AC5

    @Test
    void findingAnUnknownIdFails() {
        assertThatThrownBy(() -> directory.find(42, HQ_ADMIN)).isInstanceOf(StaffMemberNotFoundException.class);
    }

    @Test
    void updatingAnUnknownIdFails() {
        assertThatThrownBy(() -> update(42,
                        new StaffMemberChanges(null, "Staf Uji", "uji01@contoh.test", "001"), HQ_ADMIN))
                .isInstanceOf(StaffMemberNotFoundException.class);
    }

    // AC6

    @Test
    void updateChangesNameEmailAndBranchButNotUsername() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        var updated = update(id,
                new StaffMemberChanges("staf.uji01", "Nama Baru", "baru@contoh.test", "002"), HQ_ADMIN);

        assertThat(updated.username()).isEqualTo("ujia.staf.uji01");
        assertThat(updated.fullName()).isEqualTo("Nama Baru");
        assertThat(updated.email()).isEqualTo("baru@contoh.test");
        assertThat(updated.branchCode()).isEqualTo("002");
        assertThat(updated.status()).isEqualTo(StaffStatus.ACTIVE);
        assertThat(events).last().extracting("action").isEqualTo("STAFF_MEMBER_UPDATED");
    }

    @Test
    void changingTheUsernameIsRejected() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        assertThatThrownBy(() -> update(id,
                        new StaffMemberChanges("staf.lain", "Staf Uji", "uji01@contoh.test", "001"), HQ_ADMIN))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class,
                        e -> assertThat(e.fieldErrors()).containsOnlyKeys("username"));
        assertThat(directory.find(id, HQ_ADMIN).username()).isEqualTo("ujia.staf.uji01");
    }

    // Issue #12: the tenant prefix and the Keycloak write-through

    @Test
    void theTenantPrefixIsAddedUnlessTheUsernameHasIt() {
        long added = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);
        long kept = directory.create(newMember("ujia.staf.uji02", "uji02@contoh.test"), HQ_ADMIN, APPROVAL);
        long otherTenantsPrefix = directory.create(newMember("ujib.staf.uji03", "uji03@contoh.test"), HQ_ADMIN, APPROVAL);

        assertThat(repository.rows.get(added).username()).isEqualTo("ujia.staf.uji01");
        assertThat(repository.rows.get(kept).username()).isEqualTo("ujia.staf.uji02");
        assertThat(repository.rows.get(otherTenantsPrefix).username()).isEqualTo("ujia.ujib.staf.uji03");
    }

    @Test
    void theUsernameWithItsPrefixMustFitSixtyFourCharactersAndHaveANameAfterIt() {
        String fits = "u".repeat(64 - "ujia.".length());

        directory.create(newMember(fits, "uji01@contoh.test"), HQ_ADMIN, APPROVAL);
        assertThatThrownBy(() -> directory.create(newMember(fits + "u", "uji02@contoh.test"), HQ_ADMIN, APPROVAL))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class,
                        e -> assertThat(e.fieldErrors()).containsOnlyKeys("username"));
        assertThatThrownBy(() -> directory.create(newMember("ujia.", "uji03@contoh.test"), HQ_ADMIN, APPROVAL))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class,
                        e -> assertThat(e.fieldErrors()).containsOnlyKeys("username"));
        assertThat(repository.rows).hasSize(1);
    }

    @Test
    void anUpdateMayRepeatTheUsernameWithOrWithoutItsPrefix() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        update(id, new StaffMemberChanges("staf.uji01", "Nama", "uji01@contoh.test", "001"), HQ_ADMIN);
        update(id, new StaffMemberChanges("ujia.staf.uji01", "Nama", "uji01@contoh.test", "001"), HQ_ADMIN);

        assertThat(repository.rows.get(id).username()).isEqualTo("ujia.staf.uji01");
        assertThat(accounts.accounts).containsOnlyKeys("ujia.staf.uji01");
        assertThatThrownBy(() -> update(id,
                        new StaffMemberChanges("ujib.staf.uji01", "Nama", "uji01@contoh.test", "001"), HQ_ADMIN))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class,
                        e -> assertThat(e.fieldErrors()).containsOnlyKeys("username"));
    }

    @Test
    void everyActionOfAStaffMemberIsAuditedWithTheirBranch() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);
        directory.find(id, HQ_ADMIN);
        directory.list(Optional.empty(), 0, 10, HQ_ADMIN);
        update(id, new StaffMemberChanges(null, "Nama", "uji01@contoh.test", "002"), HQ_ADMIN);

        assertThat(events).hasSize(4).allSatisfy(e -> assertThat(e).isInstanceOfSatisfying(AuditableAction.class, a -> {
            assertThat(a.branchCode()).isEqualTo(HQ_ADMIN.branchCode());
            assertThat(a.actorKind()).isEqualTo(AuditableAction.ActorKind.STAFF);
        }));
    }

    @Test
    void creatingAStaffMemberCreatesTheirKeycloakUserInTheActorsTenantWithoutRoles() {
        directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        assertThat(accounts.accounts).containsOnlyKeys("ujia.staf.uji01");
        var account = accounts.accounts.get("ujia.staf.uji01");
        assertThat(account.tenantId()).isEqualTo("ujia");
        assertThat(account.account()).isEqualTo(new StaffAccounts.StaffAccount(
                "ujia.staf.uji01", "Staf Uji", "uji01@contoh.test", "001", Set.of()));
    }

    @Test
    void updatingWritesThroughAndEndsSessionsOnlyWhenTheBranchChanges() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        update(id, new StaffMemberChanges(null, "Nama Baru", "baru@contoh.test", "001"), HQ_ADMIN);
        assertThat(accounts.sessionsEnded).isEmpty();
        assertThat(accounts.accounts.get("ujia.staf.uji01").account().email()).isEqualTo("baru@contoh.test");

        update(id, new StaffMemberChanges(null, "Nama Baru", "baru@contoh.test", "002"), HQ_ADMIN);
        assertThat(accounts.sessionsEnded).containsExactly("ujia.staf.uji01");
        assertThat(accounts.accounts.get("ujia.staf.uji01").account().branchCode()).isEqualTo("002");
    }

    @Test
    void anUpdateWhoseKeycloakUserIsNotInTheTenantIsNotFound() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);
        accounts.accounts.put("ujia.staf.uji01", new InMemoryStaffAccounts.Account("ujib",
                accounts.accounts.get("ujia.staf.uji01").account()));

        assertThatThrownBy(() -> update(id,
                        new StaffMemberChanges(null, "Nama Baru", "uji01@contoh.test", "002"), HQ_ADMIN))
                .isInstanceOf(StaffMemberNotFoundException.class);
    }

    /**
     * Keycloak is called last, after the row and its audit record are written, so its failure
     * rolls both back in the real transaction.
     */
    @Test
    void keycloakIsCalledAfterTheDirectoryAndAuditWritesSoItsFailureRollsThemBack() {
        accounts.failNextCall = true;

        assertThatThrownBy(() -> directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL))
                .isInstanceOf(StaffAccountsUnavailableException.class);
        assertThat(repository.rows).hasSize(1);
        assertThat(events).extracting("action").containsExactly("STAFF_MEMBER_CREATED");
        assertThat(accounts.accounts).isEmpty();
    }

    // Issue #12: the Platform Operator's first two HQ Staff Members

    static final id.cbs.syariah.security.PlatformOperator OPERATOR =
            new id.cbs.syariah.security.PlatformOperator("platform.op1", "Platform Op");

    @Test
    void theFirstHqStaffAreCreatedWithTheHqRoleAndAuditedForThePlatformOperator() {
        var created = directory.createFirstHqStaff("ujia",
                List.of(newMember("hq1", "hq1@contoh.test"), newMember("hq2", "hq2@contoh.test")), OPERATOR);

        assertThat(created).extracting(StaffMember::username).containsExactly("ujia.hq1", "ujia.hq2");
        assertThat(accounts.accounts).containsOnlyKeys("ujia.hq1", "ujia.hq2");
        assertThat(accounts.accounts.values()).allSatisfy(a -> {
            assertThat(a.tenantId()).isEqualTo("ujia");
            assertThat(a.account().roles()).containsExactly(StaffRole.HQ);
        });
        assertThat(events).hasSize(2).allSatisfy(e -> assertThat(e).isInstanceOfSatisfying(AuditableAction.class, a -> {
            assertThat(a.action()).isEqualTo("STAFF_MEMBER_CREATED");
            assertThat(a.tenantId()).isEqualTo("ujia");
            assertThat(a.username()).isEqualTo("platform.op1");
            assertThat(a.branchCode()).isNull();
            assertThat(a.actorKind()).isEqualTo(AuditableAction.ActorKind.PLATFORM_OPERATOR);
            assertThat(a.businessDate()).isEqualTo(BUSINESS_DATE);
            assertThat(a.approvalRequestId()).isNull();
        }));
    }

    @Test
    void theFirstHqStaffAreRefusedOnceTheTenantHasAnHqStaffMember() {
        directory.createFirstHqStaff("ujia",
                List.of(newMember("hq1", "hq1@contoh.test"), newMember("hq2", "hq2@contoh.test")), OPERATOR);
        events.clear();

        assertThatThrownBy(() -> directory.createFirstHqStaff("ujia",
                        List.of(newMember("hq3", "hq3@contoh.test"), newMember("hq4", "hq4@contoh.test")), OPERATOR))
                .isInstanceOf(TenantHasHqStaffException.class);
        assertThat(repository.rows).hasSize(2);
        assertThat(events).isEmpty();
    }

    @Test
    void theFirstHqStaffNeedATenantThatHasBeenSetUp() {
        businessDate = Optional.empty();

        assertThatThrownBy(() -> directory.createFirstHqStaff("ujia",
                        List.of(newMember("hq1", "hq1@contoh.test"), newMember("hq2", "hq2@contoh.test")), OPERATOR))
                .isInstanceOf(UnknownTenantException.class);
        assertThat(repository.rows).isEmpty();
    }

    @Test
    void theFirstHqStaffAreExactlyTwoWithDifferentUsernamesAndEmails() {
        assertThatThrownBy(() -> directory.createFirstHqStaff("ujia", List.of(newMember("hq1", "hq1@contoh.test")), OPERATOR))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class, e -> assertThat(e.fieldErrors())
                        .containsExactly(Map.entry("members", "must be exactly 2 staff members")));
        assertThatThrownBy(() -> directory.createFirstHqStaff("ujia",
                        List.of(newMember("hq1", "a@contoh.test"), newMember("ujia.hq1", "b@contoh.test")), OPERATOR))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class, e -> assertThat(e.fieldErrors())
                        .containsExactly(Map.entry("members", "usernames must differ")));
        assertThatThrownBy(() -> directory.createFirstHqStaff("ujia",
                        List.of(newMember("hq1", "a@contoh.test"), newMember("hq2", "A@Contoh.test")), OPERATOR))
                .isInstanceOfSatisfying(InvalidStaffMemberException.class, e -> assertThat(e.fieldErrors())
                        .containsExactly(Map.entry("members", "emails must differ")));
        assertThat(repository.rows).isEmpty();
        assertThat(accounts.accounts).isEmpty();
    }

    // Issue #5: the check when a change is asked for, and the same rules again when it is applied

    @Test
    void checkingChangesAndAuditsNothing() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);
        events.clear();

        var checked = directory.checkCreate(newMember("staf.uji02", "uji02@contoh.test"), HQ_ADMIN);
        var current = directory.checkUpdate(id, new StaffMemberChanges(null, "Nama Baru", "baru@contoh.test", "002"), HQ_ADMIN);

        assertThat(checked.username()).isEqualTo("ujia.staf.uji02");
        assertThat(current).isEqualTo(repository.rows.get(id));
        assertThat(current.fullName()).isEqualTo("Staf Uji");
        assertThat(repository.rows).hasSize(1);
        assertThat(events).isEmpty();
        assertThat(accounts.accounts).hasSize(1);
    }

    @Test
    void theCheckOfANewMemberRefusesWhatTheCreateWould() {
        directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);

        assertThatThrownBy(() -> directory.checkCreate(newMember("staf.uji01", "lain@contoh.test"), HQ_ADMIN))
                .isInstanceOf(DuplicateStaffMemberException.class).hasMessageContaining("username");
        assertThatThrownBy(() -> directory.checkCreate(newMember("staf.uji02", "UJI01@contoh.test"), HQ_ADMIN))
                .isInstanceOf(DuplicateStaffMemberException.class).hasMessageContaining("email");
        assertThatThrownBy(() -> directory.checkCreate(new NewStaffMember("staf.uji02", "Staf", "b@contoh.test", "999"), HQ_ADMIN))
                .isInstanceOf(InvalidStaffMemberException.class).hasMessageContaining("branch");
        assertThatThrownBy(() -> directory.checkCreate(newMember("ujia.", "b@contoh.test"), HQ_ADMIN))
                .isInstanceOf(InvalidStaffMemberException.class).hasMessageContaining("username");
    }

    @Test
    void anUpdateIsRefusedWhenTheEntryIsNoLongerWhatItWas() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);
        var changes = new StaffMemberChanges(null, "Nama Baru", "uji01@contoh.test", "001");
        var before = directory.checkUpdate(id, changes, HQ_ADMIN);
        update(id, new StaffMemberChanges(null, "Nama Lain", "uji01@contoh.test", "001"), HQ_ADMIN);

        assertThatThrownBy(() -> directory.update(before, changes, HQ_ADMIN, APPROVAL))
                .isInstanceOf(StaffMemberChangedException.class);
        assertThat(repository.rows.get(id).fullName()).isEqualTo("Nama Lain");
    }

    @Test
    void theUpdateItselfRefusesAnEmailTakenOrABranchGoneSinceTheCheck() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);
        var before = repository.rows.get(id);
        directory.create(newMember("staf.uji02", "uji02@contoh.test"), HQ_ADMIN, APPROVAL);

        assertThatThrownBy(() -> directory.update(before, new StaffMemberChanges(null, "Staf Uji", "uji02@contoh.test", "001"),
                        HQ_ADMIN, APPROVAL)).isInstanceOf(DuplicateStaffMemberException.class);
        assertThatThrownBy(() -> directory.update(before, new StaffMemberChanges(null, "Staf Uji", "uji01@contoh.test", "999"),
                        HQ_ADMIN, APPROVAL)).isInstanceOf(InvalidStaffMemberException.class);
    }

    // Audit of reads (CLAUDE.md: viewing is an action too)

    @Test
    void viewingAndListingAreAudited() {
        long id = directory.create(newMember("staf.uji01", "uji01@contoh.test"), HQ_ADMIN, APPROVAL);
        events.clear();

        directory.find(id, HQ_ADMIN);
        directory.list(Optional.empty(), 0, 10, HQ_ADMIN);

        assertThat(events).extracting("action").containsExactly("STAFF_MEMBER_VIEWED", "STAFF_MEMBER_LISTED");
    }

    // Issue #16: the transaction's tenant is checked before anything else

    final StaffMemberRepository untouchedRepository = mock(StaffMemberRepository.class);
    final Branches untouchedBranches = mock(Branches.class);
    final BusinessDates untouchedBusinessDates = mock(BusinessDates.class);
    final ApplicationEventPublisher untouchedEvents = mock(ApplicationEventPublisher.class);
    final StaffAccounts untouchedAccounts = mock(StaffAccounts.class);

    StaffDirectory directoryWithUntouchedCollaborators(CurrentTenant currentTenant) {
        return new StaffDirectory(untouchedRepository, untouchedBranches, untouchedBusinessDates, untouchedEvents,
                Clock.fixed(NOW, ZoneId.of("Asia/Jakarta")), untouchedAccounts, currentTenant);
    }

    /** Every staff operation, each with input that is rejected with another exception when the tenant is right. */
    static Map<String, Consumer<StaffDirectory>> rejectedOperationsOf(StaffUser actor) {
        var changes = new StaffMemberChanges("staf.lain", "Staf Uji", "uji01@contoh.test", "999");
        return Map.of(
                "checkCreate", d -> d.checkCreate(newMember("ujia.", "uji01@contoh.test"), actor),
                "create", d -> d.create(newMember("ujia.", "uji01@contoh.test"), actor, APPROVAL),
                "checkUpdate", d -> d.checkUpdate(42, changes, actor),
                "find", d -> d.find(42, actor),
                "list", d -> d.list(Optional.empty(), -1, 0, actor),
                "update", d -> d.update(new StaffMember(42, "ujia.staf", "Staf", "s@contoh.test", "001", StaffStatus.ACTIVE),
                        changes, actor, APPROVAL));
    }

    void assertFailsBeforeAnythingElse(String name, CurrentTenant currentTenant, Consumer<StaffDirectory> operation) {
        assertThatThrownBy(() -> operation.accept(directoryWithUntouchedCollaborators(currentTenant)))
                .as(name).isExactlyInstanceOf(IllegalStateException.class);
        verifyNoInteractions(untouchedRepository, untouchedBranches, untouchedBusinessDates, untouchedEvents,
                untouchedAccounts);
    }

    @Test
    void withoutATenantEveryOperationFailsBeforeAnythingElse() {
        CurrentTenant none = () -> {
            throw new IllegalStateException("The transaction has no tenant");
        };

        rejectedOperationsOf(HQ_ADMIN).forEach((name, operation) -> assertFailsBeforeAnythingElse(name, none, operation));
        rejectedOperationsOf(null).forEach((name, operation) -> assertFailsBeforeAnythingElse(name, none, operation));
        assertFailsBeforeAnythingElse("createFirstHqStaff", none, d -> d.createFirstHqStaff("ujia", List.of(), null));
    }

    @Test
    void anActorOfAnotherTenantIsRefusedBeforeAnythingElse() {
        CurrentTenant tenantB = () -> "ujib";

        rejectedOperationsOf(HQ_ADMIN).forEach((name, operation) -> assertFailsBeforeAnythingElse(name, tenantB, operation));
        assertFailsBeforeAnythingElse("createFirstHqStaff", tenantB, d -> d.createFirstHqStaff("ujia", List.of(), null));
        assertFailsBeforeAnythingElse("createFirstHqStaff for no tenant", tenantB,
                d -> d.createFirstHqStaff(null, List.of(), OPERATOR));
    }

    /**
     * Enforces the table's unique username and unique lower(email) the way Postgres does, by
     * throwing {@link DuplicateKeyException}, so a service that skipped its own checks fails here
     * too. Ids are assigned in insert order. Timestamps are not kept.
     */
    static final class InMemoryStaffMembers implements StaffMemberRepository {

        final Map<Long, StaffMember> rows = new LinkedHashMap<>();
        long nextId = 1;

        @Override
        public long insert(NewStaffMember member, StaffStatus status, Instant at) {
            requireUnique(member.username(), member.email(), null);
            long id = nextId++;
            rows.put(id, new StaffMember(id, member.username(), member.fullName(), member.email(), member.branchCode(), status));
            return id;
        }

        @Override
        public Optional<StaffMember> findById(long id) {
            return Optional.ofNullable(rows.get(id));
        }

        @Override
        public Optional<StaffMember> findByIdForUpdate(long id) {
            return findById(id);
        }

        @Override
        public boolean existsByUsername(String username) {
            return rows.values().stream().anyMatch(m -> m.username().equals(username));
        }

        @Override
        public Optional<Long> findIdByEmailIgnoringCase(String email) {
            return rows.values().stream()
                    .filter(m -> m.email().toLowerCase(Locale.ROOT).equals(email.toLowerCase(Locale.ROOT)))
                    .map(StaffMember::id)
                    .findFirst();
        }

        @Override
        public void update(long id, String fullName, String email, String branchCode, Instant at) {
            var m = rows.get(id);
            requireUnique(m.username(), email, id);
            rows.put(id, new StaffMember(id, m.username(), fullName, email, branchCode, m.status()));
        }

        private void requireUnique(String username, String email, Long self) {
            for (var m : rows.values()) {
                if (Long.valueOf(m.id()).equals(self)) {
                    continue;
                }
                if (m.username().equals(username)) {
                    throw new DuplicateKeyException("staff_member_username_key");
                }
                if (m.email().toLowerCase(Locale.ROOT).equals(email.toLowerCase(Locale.ROOT))) {
                    throw new DuplicateKeyException("staff_member_email_key");
                }
            }
        }

        @Override
        public StaffPage findPage(Optional<StaffStatus> status, int page, int size) {
            var matching = rows.values().stream().filter(m -> status.map(s -> m.status() == s).orElse(true)).toList();
            var content = matching.stream().skip((long) page * size).limit(size).toList();
            return new StaffPage(content, page, size, matching.size());
        }

        @Override
        public void lockHqOnboarding() {}

        void setStatus(long id, StaffStatus status) {
            var m = rows.get(id);
            rows.put(id, new StaffMember(id, m.username(), m.fullName(), m.email(), m.branchCode(), status));
        }
    }
}
