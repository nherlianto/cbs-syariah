package id.cbs.syariah.security;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.callAsPlatformOperator;
import static id.cbs.syariah.security.TestStaff.callWith;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Work with no login runs in the tenant it names, and only there (issue #16). Tenant A has one
 * branch, tenant B two. Test data is synthetic.
 */
@SpringBootTest
class TenantScopeTests {

    static final String A = "utsa";
    static final String B = "utsb";
    static final StaffUser STAFF_A = staff(A, "utsa.hq1", "001", StaffRole.HQ);
    static final StaffUser STAFF_B = staff(B, "utsb.hq1", "001", StaffRole.HQ);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    TenantScope scope;

    @Autowired
    PlatformTenantScope platformScope;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    DSLContext dsl;

    final DSLContext owner = TestDatabase.SHARED.owner();
    final ExecutorService oneThread = Executors.newSingleThreadExecutor();

    @BeforeEach
    void setUp() {
        cleanUp();
        owner.execute("insert into branch (tenant_id, code, name) values"
                + " ('utsa', '001', 'Pusat A'), ('utsb', '001', 'Pusat B'), ('utsb', '002', 'Cabang B')");
    }

    @AfterEach
    void cleanUp() {
        owner.execute("delete from branch where tenant_id in ('utsa', 'utsb')");
    }

    @AfterEach
    void stopThread() {
        oneThread.shutdownNow();
    }

    /** The names of the branches a new transaction on this thread can see. */
    List<String> visibleBranches() {
        return tx.execute(s -> dsl.fetch("select name from branch order by name").getValues(0, String.class));
    }

    int write(String sql) {
        return tx.execute(s -> dsl.execute(sql));
    }

    /** Runs the work on the one other thread; what it throws is the cause of the exception. */
    <T> T onTheOtherThread(Callable<T> work) {
        try {
            return oneThread.submit(work).get();
        } catch (InterruptedException | ExecutionException e) {
            throw new AssertionError(e);
        }
    }

    // R1: every transaction inside the scope belongs to the named tenant

    @Test
    void transactionsInsideTheScopeSeeAndWriteOnlyThatTenant() {
        var seen = scope.callInTenant(B, () -> {
            write("insert into branch (code, name) values ('003', 'Cabang B2')");
            return List.of(visibleBranches(), visibleBranches());
        });

        var branchesOfB = List.of("Cabang B", "Cabang B2", "Pusat B");
        assertThat(seen).containsExactly(branchesOfB, branchesOfB);
        assertThat(owner.fetchValue("select tenant_id from branch where name = 'Cabang B2'")).isEqualTo(B);
    }

    @Test
    void runInTenantScopesTransactionsTheSameWay() {
        var seen = new ArrayList<List<String>>();

        scope.runInTenant(A, () -> {
            write("insert into branch (code, name) values ('002', 'Cabang A')");
            seen.add(visibleBranches());
            seen.add(visibleBranches());
        });

        var branchesOfA = List.of("Cabang A", "Pusat A");
        assertThat(seen).containsExactly(branchesOfA, branchesOfA);
        assertThat(owner.fetchValue("select tenant_id from branch where name = 'Cabang A'")).isEqualTo(A);
    }

    // R2: the scope ends with the action and is not inherited

    @Test
    void theScopeEndsWhenTheActionReturnsOrThrows() {
        assertThat(scope.callInTenant(A, this::visibleBranches)).containsExactly("Pusat A");
        assertThat(visibleBranches()).isEmpty();

        assertThatThrownBy(() -> scope.runInTenant(A, () -> {
            assertThat(visibleBranches()).containsExactly("Pusat A");
            throw new IllegalStateException("gagal");
        })).hasMessage("gagal");
        assertThat(visibleBranches()).isEmpty();
    }

    @Test
    void workHandedToAnotherThreadDoesNotInheritTheScope() {
        // The executor starts its thread on the first submit, so an inheritable holder would be copied to it.
        var seen = scope.callInTenant(A, () -> onTheOtherThread(this::visibleBranches));

        assertThat(seen).isEmpty();
    }

    // R3: what the scope refuses

    @Test
    void malformedTenantIdsAreRefused() {
        var ran = new AtomicBoolean();
        for (var tenant : new String[] {null, "", "UTSA", "uts'a", "a", "a".repeat(33), "utsa\n"}) {
            assertThatThrownBy(() -> scope.runInTenant(tenant, () -> ran.set(true)))
                    .as("tenant id %s", tenant)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(ran).isFalse();
    }

    @Test
    void theShortestAndLongestTenantIdsAreAccepted() {
        for (var tenant : List.of("ua", "a".repeat(32))) {
            String enforced = scope.callInTenant(tenant,
                    () -> tx.execute(s -> dsl.fetchSingle("select current_tenant_id()").get(0, String.class)));
            assertThat(enforced).isEqualTo(tenant);
        }
    }

    @Test
    void theScopeCannotStartInsideATransaction() {
        var ran = new AtomicBoolean();

        assertThatThrownBy(() -> tx.executeWithoutResult(s -> scope.runInTenant(A, () -> ran.set(true))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("outside a transaction");
        assertThat(ran).isFalse();
    }

    @Test
    void scopesDoNotNest() {
        var ran = new AtomicBoolean();

        assertThatThrownBy(() -> scope.runInTenant(A, () -> scope.runInTenant(B, () -> ran.set(true))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("does not nest");
        assertThatThrownBy(() -> scope.runInTenant(A, () -> scope.runInTenant(A, () -> ran.set(true))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("does not nest");
        assertThat(ran).isFalse();
    }

    @Test
    void aRefusedNestedScopeLeavesTheOuterOneInPlace() {
        var seen = scope.callInTenant(A, () -> {
            assertThatThrownBy(() -> scope.runInTenant(B, () -> {})).hasMessageContaining("does not nest");
            return visibleBranches();
        });

        assertThat(seen).containsExactly("Pusat A");
    }

    @Test
    void theTwoKindsOfScopeDoNotNestInEachOther() {
        var ran = new AtomicBoolean();

        assertThatThrownBy(() -> scope.callInTenant(A, () -> callAsPlatformOperator("platform.op1",
                        () -> platformScope.callInTenant(B, () -> ran.getAndSet(true)))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("does not nest");
        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", () -> platformScope.callInTenant(B,
                        () -> callWith(null, () -> scope.callInTenant(A, () -> ran.getAndSet(true))))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("does not nest");
        assertThat(ran).isFalse();
    }

    // R4: who may enter

    @Test
    void onlyNoLoginOrStaffOfTheSameTenantMayEnter() {
        var ran = new AtomicBoolean();
        var anonymous = new AnonymousAuthenticationToken("key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));
        var another = UsernamePasswordAuthenticationToken.authenticated("utsa.hq1", null, AuthorityUtils.createAuthorityList("ROLE_HQ"));

        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", () -> scope.callInTenant(A, () -> ran.getAndSet(true))))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> callWith(anonymous, () -> scope.callInTenant(A, () -> ran.getAndSet(true))))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> callWith(another, () -> scope.callInTenant(A, () -> ran.getAndSet(true))))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(ran).isFalse();

        assertThat(callWith(null, () -> scope.callInTenant(A, this::visibleBranches))).containsExactly("Pusat A");
        assertThat(callAs(STAFF_A, () -> scope.callInTenant(A, this::visibleBranches))).containsExactly("Pusat A");
    }

    // R5: the staff member and the explicit tenant must agree

    @Test
    void staffOfTheSameTenantMayEnter() {
        assertThat(callAs(STAFF_B, () -> scope.callInTenant(B, this::visibleBranches)))
                .containsExactly("Cabang B", "Pusat B");
    }

    @Test
    void staffOfAnotherTenantCannotEnterAndNothingRuns() {
        var ran = new AtomicBoolean();

        assertThatThrownBy(() -> callAs(STAFF_A, () -> scope.callInTenant(B, () -> ran.getAndSet(true))))
                .isExactlyInstanceOf(IllegalStateException.class);

        assertThat(ran).isFalse();
        assertThat(callAs(STAFF_A, this::visibleBranches)).containsExactly("Pusat A");
    }

    @Test
    void aStaffMemberWhoChangesInsideTheScopeFailsTheNextTransaction() {
        var ran = new AtomicBoolean();

        var afterwards = scope.callInTenant(A, () -> {
            assertThatThrownBy(() -> callAs(STAFF_B, () -> tx.execute(s -> ran.getAndSet(true))))
                    .isExactlyInstanceOf(IllegalStateException.class);
            return visibleBranches();
        });

        assertThat(ran).isFalse();
        assertThat(afterwards).containsExactly("Pusat A");
        assertThat(callAs(STAFF_B, this::visibleBranches)).containsExactly("Cabang B", "Pusat B");
    }

    @Test
    void aStaffMemberOfAnotherTenantInsideThePlatformScopeFailsTheNextTransaction() {
        var ran = new AtomicBoolean();

        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", () -> platformScope.callInTenant(B,
                        () -> callAs(STAFF_A, () -> tx.execute(s -> ran.getAndSet(true))))))
                .isExactlyInstanceOf(IllegalStateException.class);

        assertThat(ran).isFalse();
        assertThat(callAs(STAFF_A, this::visibleBranches)).containsExactly("Pusat A");
    }

    // R11: isolation and pooled threads

    @Test
    void workScopedToTenantBCannotReadOrWriteTenantA() {
        scope.runInTenant(B, () -> {
            assertThat(visibleBranches()).containsExactly("Cabang B", "Pusat B");
            int read = tx.execute(s -> dsl.fetchCount(DSL.table("branch"), DSL.field("tenant_id").eq(A)));
            assertThat(read).isZero();
            assertThat(write("update branch set name = 'Diambil' where tenant_id = 'utsa'")).isZero();
            assertThat(write("delete from branch where tenant_id = 'utsa'")).isZero();
            assertThatThrownBy(() -> write("insert into branch (tenant_id, code, name) values ('utsa', '009', 'Palsu')"))
                    .isInstanceOf(DataAccessException.class)
                    .rootCause().hasMessageContaining("row-level security");
        });

        assertThat(owner.fetch("select code, name from branch where tenant_id = 'utsa'").map(r -> r.intoList()))
                .containsExactly(List.of("001", "Pusat A"));
    }

    @Test
    void scopesOnOnePooledThreadEachSeeOnlyTheirOwnTenant() {
        var branchesOfB = List.of("Cabang B", "Pusat B");

        assertThat(onTheOtherThread(() -> scope.callInTenant(A, this::visibleBranches))).containsExactly("Pusat A");
        assertThat(onTheOtherThread(() -> scope.callInTenant(B, this::visibleBranches))).isEqualTo(branchesOfB);

        onTheOtherThread(() -> {
            assertThatThrownBy(() -> scope.runInTenant(A, () -> tx.executeWithoutResult(s -> {
                assertThat(dsl.fetchCount(DSL.table("branch"))).isOne();
                throw new IllegalStateException("gagal");
            }))).hasMessage("gagal");
            return null;
        });
        assertThat(onTheOtherThread(() -> scope.callInTenant(B, this::visibleBranches))).isEqualTo(branchesOfB);

        assertThat(onTheOtherThread(this::visibleBranches)).isEmpty();
    }

    // Acting as the system (issue #21, C2)

    @Test
    void theSystemActorIsKnownOnlyInsideItsScope() {
        assertThat(SystemActor.find()).isEmpty();
        scope.runAsSystem(B, SystemActor.EOD, () -> {
            assertThat(SystemActor.find()).contains(SystemActor.EOD);
            assertThat(visibleBranches()).containsExactly("Cabang B", "Pusat B");
        });
        assertThat(SystemActor.find()).isEmpty();
        assertThatThrownBy(() -> scope.runAsSystem(B, SystemActor.EOD, () -> {
            throw new IllegalArgumentException("uji");
        })).hasMessage("uji");
        assertThat(SystemActor.find()).isEmpty();
        scope.runInTenant(B, () -> assertThat(SystemActor.find()).as("a tenant scope alone names nobody").isEmpty());
    }

    @Test
    void nobodyWithALoginMayActAsTheSystem() {
        Runnable asSystem = () -> scope.runAsSystem(A, SystemActor.EOD, () -> {
            throw new AssertionError("must not run");
        });
        assertThatThrownBy(() -> callAs(STAFF_A, () -> {
            asSystem.run();
            return null;
        })).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> callWith(new AnonymousAuthenticationToken("k", "anonim", AuthorityUtils.createAuthorityList("X")), () -> {
            asSystem.run();
            return null;
        })).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void theSystemsScopeDoesNotNest() {
        scope.runAsSystem(A, SystemActor.EOD, () -> {
            assertThatThrownBy(() -> scope.runInTenant(B, () -> {})).isInstanceOf(IllegalStateException.class);
            assertThat(SystemActor.find()).contains(SystemActor.EOD);
        });
    }
}
