package id.cbs.syariah.staff;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.callAsPlatformOperator;
import static id.cbs.syariah.security.TestStaff.runAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.PlatformOperator;
import id.cbs.syariah.security.PlatformTenantScope;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.security.TenantScope;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The staff directory against the real database when the transaction has no tenant, another tenant
 * than the actor, or runs on another thread (issue #16). Each tenant starts with one staff member.
 * Test data is synthetic.
 */
@SpringBootTest
@Import(InMemoryStaffAccounts.Config.class)
class StaffDirectoryTenantTests {

    static final StaffUser STAFF_A = staff("ujia", "ujia.hq", "001", StaffRole.HQ);
    static final StaffUser STAFF_B = staff("ujib", "ujib.hq", "001", StaffRole.HQ);
    static final PlatformOperator OPERATOR = new PlatformOperator("platform.op1", "Platform Op");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    StaffDirectory directory;

    @Autowired
    TenantScope tenantScope;

    @Autowired
    PlatformTenantScope platformScope;

    @Autowired
    InMemoryStaffAccounts accounts;

    final DSLContext owner = TestDatabase.SHARED.owner();
    final ExecutorService otherThread = Executors.newSingleThreadExecutor();

    long idInA;
    long idInB;
    /** The audit log is append-only, so tests look only at records after this one. */
    long auditBaseline;

    @BeforeEach
    void setUp() {
        cleanUp();
        accounts.clear();
        owner.execute("insert into branch (tenant_id, code, name) values ('ujia', '001', 'Pusat A'), ('ujib', '001', 'Pusat B')");
        owner.execute("insert into business_date (tenant_id, business_date) values ('ujia', ?), ('ujib', ?)",
                LocalDate.of(2020, 1, 2), LocalDate.of(2021, 6, 30));
        idInA = seedStaffMember("ujia");
        idInB = seedStaffMember("ujib");
        auditBaseline = ((Number) owner.fetchValue("select coalesce(max(id), 0) from audit_record")).longValue();
    }

    @AfterEach
    void cleanUp() {
        for (var table : List.of("staff_member", "branch", "business_date")) {
            owner.execute("delete from " + table + " where tenant_id in ('ujia', 'ujib')");
        }
    }

    @AfterEach
    void stopThread() {
        otherThread.shutdownNow();
    }

    long seedStaffMember(String tenantId) {
        return ((Number) owner.fetchValue("insert into staff_member (tenant_id, username, full_name, email, branch_code,"
                        + " status, created_at, updated_at) values (?, ?, 'Staf Uji', 'staf@contoh.test', '001', 'ACTIVE', now(), now())"
                        + " returning id", tenantId, tenantId + ".staf")).longValue();
    }

    static NewStaffMember member(String name) {
        return new NewStaffMember(name, "Staf Baru", name + "@contoh.test", "001");
    }

    /** A tenant's seeded entry as {@link #seedStaffMember} made it. */
    static StaffMember current(long id, String tenantId) {
        return new StaffMember(id, tenantId + ".staf", "Staf Uji", "staf@contoh.test", "001", StaffStatus.ACTIVE);
    }

    static StaffMemberChanges changes() {
        return new StaffMemberChanges(null, "Diubah", "diubah@contoh.test", "001");
    }

    /** Every operation on tenant A, each of which succeeds, or is refused for A's own rules, in A's transaction. */
    Map<String, Runnable> operationsOnTenantA(StaffUser actor) {
        return Map.of(
                "create", () -> directory.create(member("baru"), actor, 7),
                "checkCreate", () -> directory.checkCreate(member("baru"), actor),
                "find", () -> directory.find(idInA, actor),
                "list", () -> directory.list(Optional.empty(), 0, 10, actor),
                "update", () -> directory.update(current(idInA, "ujia"), changes(), actor, 7),
                "checkUpdate", () -> directory.checkUpdate(idInA, changes(), actor),
                "createFirstHqStaff", () -> directory.createFirstHqStaff("ujia", List.of(member("hq1"), member("hq2")), OPERATOR));
    }

    void assertNothingWasWrittenOrSentToKeycloak() {
        assertThat(owner.fetch("select username, full_name from staff_member where tenant_id in ('ujia', 'ujib') order by username")
                        .map(r -> r.intoList()))
                .containsExactly(List.of("ujia.staf", "Staf Uji"), List.of("ujib.staf", "Staf Uji"));
        assertThat(auditedActionsIn("ujia")).isEmpty();
        assertThat(auditedActionsIn("ujib")).isEmpty();
        assertThat(accounts.accounts).isEmpty();
    }

    List<String> auditedActionsIn(String tenantId) {
        return owner.select(DSL.field("action", String.class)).from("audit_record")
                .where(DSL.field("tenant_id").eq(tenantId)).and(DSL.field("id", Long.class).gt(auditBaseline))
                .orderBy(DSL.field("id")).fetch(0, String.class);
    }

    /** What the work on the other thread returned; what it threw is thrown wrapped in ExecutionException. */
    <T> T onTheOtherThread(Callable<T> work) throws Exception {
        return otherThread.submit(work).get();
    }

    @Test
    void withoutATenantEveryOperationFails() {
        operationsOnTenantA(STAFF_A).forEach((name, operation) -> {
            assertThatThrownBy(operation::run).as("%s with no caller", name)
                    .isExactlyInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");
            assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", () -> {
                operation.run();
                return null;
            })).as("%s as a Platform Operator", name)
                    .isExactlyInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");
        });

        assertNothingWasWrittenOrSentToKeycloak();
    }

    @Test
    void anActorOfAnotherTenantIsRefused() {
        var operations = new java.util.HashMap<>(operationsOnTenantA(STAFF_B));
        operations.remove("createFirstHqStaff"); // its actor has no tenant; see below
        operations.forEach((name, operation) -> {
            assertThatThrownBy(() -> runAs(STAFF_A, operation)).as("%s in staff A's transaction", name)
                    .isExactlyInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> tenantScope.runInTenant("ujia", operation)).as("%s in A's scope", name)
                    .isExactlyInstanceOf(IllegalStateException.class);
        });
        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", () -> platformScope.callInTenant("ujib",
                        () -> directory.createFirstHqStaff("ujia", List.of(member("hq1"), member("hq2")), OPERATOR))))
                .isExactlyInstanceOf(IllegalStateException.class);

        assertNothingWasWrittenOrSentToKeycloak();
    }

    @Test
    void onAnotherThreadWithoutATenantEveryOperationFails() {
        operationsOnTenantA(STAFF_A).forEach((name, operation) -> {
            Future<?> startedByStaff = callAs(STAFF_A, () -> otherThread.submit(operation));
            assertThatThrownBy(startedByStaff::get).as("%s started by staff", name).isInstanceOf(ExecutionException.class)
                    .cause().isExactlyInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");

            Future<?> startedInAScope = tenantScope.callInTenant("ujia", () -> otherThread.submit(operation));
            assertThatThrownBy(startedInAScope::get).as("%s started in a scope", name).isInstanceOf(ExecutionException.class)
                    .cause().isExactlyInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");
        });

        assertNothingWasWrittenOrSentToKeycloak();
    }

    @Test
    void onAnotherThreadInsideAScopeTheTenantsStaffAreSeen() throws Exception {
        assertThat(onTheOtherThread(() -> tenantScope.callInTenant("ujia", () -> directory.find(idInA, STAFF_A))).username())
                .isEqualTo("ujia.staf");
        assertThat(onTheOtherThread(() -> tenantScope.callInTenant("ujia",
                        () -> directory.list(Optional.empty(), 0, 10, STAFF_A))).content())
                .extracting(StaffMember::username).containsExactly("ujia.staf");
        long created = onTheOtherThread(() -> tenantScope.callInTenant("ujia", () -> directory.create(member("baru"), STAFF_A, 7)));

        onTheOtherThread(() -> tenantScope.callInTenant("ujia", () -> directory.update(
                directory.checkUpdate(created, changes(), STAFF_A), changes(), STAFF_A, 7)));

        var row = owner.fetchSingle("select tenant_id, username, full_name from staff_member where id = ?", created);
        assertThat(row.intoList()).containsExactly("ujia", "ujia.baru", "Diubah");
        assertThat(owner.fetchValue("select full_name from staff_member where id = ?", idInB)).isEqualTo("Staf Uji");
        assertThat(auditedActionsIn("ujia")).containsExactly(
                "STAFF_MEMBER_VIEWED", "STAFF_MEMBER_LISTED", "STAFF_MEMBER_CREATED", "STAFF_MEMBER_UPDATED");
        assertThat(auditedActionsIn("ujib")).isEmpty();
    }

    @Test
    void inTenantBsScopeTenantAsStaffAreNotFound() {
        tenantScope.runInTenant("ujib", () -> {
            assertThatThrownBy(() -> directory.find(idInA, STAFF_B)).isInstanceOf(StaffMemberNotFoundException.class);
            assertThatThrownBy(() -> directory.checkUpdate(idInA, changes(), STAFF_B))
                    .isInstanceOf(StaffMemberNotFoundException.class);
            assertThatThrownBy(() -> directory.update(current(idInA, "ujia"), changes(), STAFF_B, 7))
                    .isInstanceOf(StaffMemberNotFoundException.class);
        });
        assertNothingWasWrittenOrSentToKeycloak();

        assertThat(tenantScope.callInTenant("ujib", () -> directory.list(Optional.empty(), 0, 10, STAFF_B)).content())
                .extracting(StaffMember::id).containsExactly(idInB);
    }
}
