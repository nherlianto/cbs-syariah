package id.cbs.syariah.security;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.callAsPlatformOperator;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
    PlatformTenantScope platformScope;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    DSLContext dsl;

    final DSLContext owner = TestDatabase.SHARED.owner();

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

    int visibleBranches() {
        return tx.execute(s -> dsl.fetchCount(DSL.table("branch")));
    }

    // R5: the staff member and the explicit tenant must agree

    @Test
    void aStaffMemberOfAnotherTenantInsideThePlatformScopeFailsTheNextTransaction() {
        var ran = new AtomicBoolean();

        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", () -> platformScope.callInTenant(B,
                        () -> callAs(STAFF_A, () -> tx.execute(s -> {
                            ran.set(true);
                            return 0;
                        })))))
                .isExactlyInstanceOf(IllegalStateException.class);

        assertThat(ran).isFalse();
        assertThat(callAs(STAFF_A, this::visibleBranches)).isEqualTo(1);
    }
}
