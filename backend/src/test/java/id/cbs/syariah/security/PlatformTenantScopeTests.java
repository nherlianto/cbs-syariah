package id.cbs.syariah.security;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.callAsPlatformOperator;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A Platform Operator's request may act inside one named tenant for onboarding (issue #12), and
 * nothing else can use that door.
 */
@SpringBootTest
class PlatformTenantScopeTests {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    PlatformTenantScope scope;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    DSLContext dsl;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        cleanUp();
        owner.execute("insert into branch (tenant_id, code, name) values ('ujsa', '001', 'A'), ('ujsb', '001', 'B'), ('ujsb', '002', 'B2')");
    }

    @AfterEach
    void cleanUp() {
        owner.execute("delete from branch where tenant_id in ('ujsa', 'ujsb')");
    }

    int visibleBranches() {
        return tx.execute(s -> dsl.fetchCount(DSL.table("branch")));
    }

    @Test
    void aPlatformOperatorsTransactionsInsideTheScopeSeeOnlyThatTenant() {
        assertThat(callAsPlatformOperator("platform.op1", () -> scope.callInTenant("ujsb", this::visibleBranches)))
                .isEqualTo(2);
        assertThat(callAsPlatformOperator("platform.op1", () -> scope.callInTenant("ujsa", this::visibleBranches)))
                .isEqualTo(1);
    }

    @Test
    void outsideTheScopeAPlatformOperatorSeesNoTenantRows() {
        callAsPlatformOperator("platform.op1", () -> scope.callInTenant("ujsb", this::visibleBranches));

        assertThat(callAsPlatformOperator("platform.op1", this::visibleBranches)).isZero();
    }

    @Test
    void staffCannotUseTheScope() {
        var hq = staff("ujsa", "ujsa.hq", "001", StaffRole.HQ);

        assertThatThrownBy(() -> callAs(hq, () -> scope.callInTenant("ujsb", this::visibleBranches)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void anUnauthenticatedCallerCannotUseTheScope() {
        assertThatThrownBy(() -> scope.callInTenant("ujsb", this::visibleBranches))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void theScopeCannotStartInsideATransaction() {
        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1",
                        () -> tx.execute(s -> scope.callInTenant("ujsb", () -> 0))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("outside a transaction");
    }

    @Test
    void theScopeDoesNotNest() {
        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1",
                        () -> scope.callInTenant("ujsa", () -> scope.callInTenant("ujsb", () -> 0))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("does not nest");
    }

    @Test
    void theScopeEndsWhenTheActionThrows() {
        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", () -> scope.callInTenant("ujsb", () -> {
            throw new IllegalStateException("gagal");
        }))).hasMessage("gagal");

        assertThat(callAsPlatformOperator("platform.op1", this::visibleBranches)).isZero();
    }

    @Test
    void malformedTenantIdsAreRefused() {
        for (var tenant : new String[] {null, "", "UJSA", "ujs'a", "a"}) {
            assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", () -> scope.callInTenant(tenant, () -> 0)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
