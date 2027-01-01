package id.cbs.syariah.branch;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.callAsPlatformOperator;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.security.TenantScope;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** Branches belong to a tenant; codes are unique per tenant (ADR 0008). Test data is synthetic. */
@SpringBootTest
class BranchesTests {

    static final StaffUser STAFF_A = staff("ujia", "ujia.hq1", "001", StaffRole.HQ);
    static final StaffUser STAFF_B = staff("ujib", "ujib.hq1", "001", StaffRole.HQ);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    Branches branches;

    @Autowired
    TenantScope tenantScope;

    @Autowired
    DSLContext dsl;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        cleanUp();
        writeAs(STAFF_A, "insert into branch (code, name) values ('001', 'Kantor Pusat A'), ('002', 'Cabang A')");
    }

    @AfterEach
    void cleanUp() {
        owner.execute("delete from branch where tenant_id in ('ujia', 'ujib')");
    }

    void writeAs(StaffUser staff, String sql) {
        callAs(staff, () -> tx.execute(s -> dsl.execute(sql)));
    }

    String nameOf(String tenantId, String code) {
        return owner.fetchValue("select name from branch where tenant_id = ? and code = ?", tenantId, code).toString();
    }

    @Test
    void aTenantsOwnBranchesExist() {
        assertThat(callAs(STAFF_A, () -> branches.exists("001"))).isTrue();
        assertThat(callAs(STAFF_A, () -> branches.exists("002"))).isTrue();
    }

    @Test
    void unknownBranchCodesDoNotExist() {
        assertThat(callAs(STAFF_A, () -> branches.exists("999"))).isFalse();
        assertThat(callAs(STAFF_A, () -> branches.exists(""))).isFalse();
        assertThat(callAs(STAFF_A, () -> branches.exists(null))).isFalse();
    }

    @Test
    void anotherTenantCannotSeeThem() {
        assertThat(callAs(STAFF_B, () -> branches.exists("002"))).isFalse();
        int visible = callAs(STAFF_B, () -> tx.execute(s -> dsl.fetchCount(org.jooq.impl.DSL.table("branch"))));
        assertThat(visible).isZero();
    }

    @Test
    void withoutATenantTheLookupFails() {
        for (var code : new String[] {"002", "999", null}) {
            assertThatThrownBy(() -> branches.exists(code)).as("no caller, code %s", code)
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", () -> branches.exists(code)))
                    .as("Platform Operator, code %s", code)
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    // Issue #16: on another thread

    @Test
    void onAnotherThreadWithoutATenantTheLookupFails() {
        var thread = Executors.newSingleThreadExecutor();
        try {
            var startedByStaff = callAs(STAFF_A, () -> thread.submit(() -> branches.exists("002")));
            assertThatThrownBy(startedByStaff::get).isInstanceOf(ExecutionException.class)
                    .cause().isInstanceOf(IllegalStateException.class);

            var startedInAScope = tenantScope.callInTenant("ujia", () -> thread.submit(() -> branches.exists("002")));
            assertThatThrownBy(startedInAScope::get).isInstanceOf(ExecutionException.class)
                    .cause().isInstanceOf(IllegalStateException.class);
        } finally {
            thread.shutdownNow();
        }
    }

    @Test
    void onAnotherThreadInsideAScopeTheTenantsBranchesExist() throws Exception {
        writeAs(STAFF_B, "insert into branch (code, name) values ('009', 'Cabang B')");
        var thread = Executors.newSingleThreadExecutor();
        try {
            assertThat(thread.submit(() -> existInScope("ujia")).get()).containsExactly(true, false);
            assertThat(thread.submit(() -> existInScope("ujib")).get()).containsExactly(false, true);
        } finally {
            thread.shutdownNow();
        }
    }

    /** Whether A's branch 002 and B's branch 009 exist for work scoped to this tenant. */
    List<Boolean> existInScope(String tenantId) {
        return tenantScope.callInTenant(tenantId, () -> List.of(branches.exists("002"), branches.exists("009")));
    }

    @Test
    void anotherTenantCannotChangeOrDeleteThem() {
        int updated = callAs(STAFF_B, () -> tx.execute(s -> dsl.execute("update branch set name = 'Diambil' where code = '002'")));
        int deleted = callAs(STAFF_B, () -> tx.execute(s -> dsl.execute("delete from branch where tenant_id = 'ujia'")));

        assertThat(updated).isZero();
        assertThat(deleted).isZero();
        assertThat(nameOf("ujia", "002")).isEqualTo("Cabang A");
    }

    @Test
    void anotherTenantCannotWriteABranchIntoIt() {
        assertThatThrownBy(() -> writeAs(STAFF_B, "insert into branch (tenant_id, code, name) values ('ujia', '003', 'Palsu')"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");
        writeAs(STAFF_B, "insert into branch (code, name) values ('009', 'Cabang B')");
        assertThatThrownBy(() -> writeAs(STAFF_B, "update branch set tenant_id = 'ujia' where code = '009'"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");

        assertThat(callAs(STAFF_A, () -> branches.exists("003"))).isFalse();
        assertThat(callAs(STAFF_A, () -> branches.exists("009"))).isFalse();
    }

    @Test
    void codesAreUniquePerTenant() {
        writeAs(STAFF_B, "insert into branch (code, name) values ('002', 'Cabang B')");

        assertThat(callAs(STAFF_B, () -> branches.exists("002"))).isTrue();
        assertThat(nameOf("ujia", "002")).isEqualTo("Cabang A");
        assertThat(nameOf("ujib", "002")).isEqualTo("Cabang B");
        assertThatThrownBy(() -> writeAs(STAFF_A, "insert into branch (code, name) values ('002', 'Cabang A lagi')"))
                .isInstanceOf(DuplicateKeyException.class);
    }
}
