package id.cbs.syariah.security;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.callAsPlatformOperator;
import static id.cbs.syariah.security.TestStaff.callWith;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** {@link CurrentTenant} reports the tenant the database is enforcing, or fails (issue #16). */
@SpringBootTest
class CurrentTenantTests {

    static final StaffUser STAFF_A = staff("utsa", "utsa.hq1", "001", StaffRole.HQ);
    static final StaffUser STAFF_B = staff("utsb", "utsb.hq1", "001", StaffRole.HQ);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    CurrentTenant currentTenant;

    @Autowired
    TenantScope scope;

    @Autowired
    PlatformTenantScope platformScope;

    @Autowired
    TransactionTemplate tx;

    String inTransaction() {
        return tx.execute(s -> currentTenant.require());
    }

    @Test
    void itIsTheTenantOfTheStaffMemberOrTheScope() {
        assertThat(callAs(STAFF_A, this::inTransaction)).isEqualTo("utsa");
        assertThat(scope.callInTenant("utsb", this::inTransaction)).isEqualTo("utsb");
        assertThat(callAsPlatformOperator("platform.op1", () -> platformScope.callInTenant("utsa", this::inTransaction)))
                .isEqualTo("utsa");
    }

    @Test
    void outsideATransactionItFailsEvenForLoggedInStaffAndInAScope() {
        assertThatThrownBy(() -> callAs(STAFF_A, currentTenant::require))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("No transaction");
        assertThatThrownBy(() -> scope.callInTenant("utsa", currentTenant::require))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("No transaction");
    }

    @Test
    void inATransactionWithNoTenantItFails() {
        assertThatThrownBy(this::inTransaction)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");
        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", this::inTransaction))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");
    }

    @Test
    void whenTheStaffMemberChangesTenantInsideTheTransactionItFails() {
        assertThatThrownBy(() -> callAs(STAFF_A, () -> tx.execute(s -> callAs(STAFF_B, currentTenant::require))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("utsa").hasMessageContaining("utsb");
        assertThatThrownBy(() -> scope.callInTenant("utsa",
                        () -> tx.execute(s -> callAs(STAFF_B, currentTenant::require))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("utsa").hasMessageContaining("utsb");
    }

    /** The answer is the database's, so a caller who appears after the transaction began does not change it. */
    @Test
    void staffWhoAppearInsideATransactionBegunWithNoTenantStillHaveNone() {
        assertThatThrownBy(() -> tx.execute(s -> callAs(STAFF_A, currentTenant::require)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");
    }

    @Test
    void aThreadThatNamesNoTenantIsNotAConflict() {
        String tenantId = callAs(STAFF_A, () -> tx.execute(s -> callWith(null, currentTenant::require)));

        assertThat(tenantId).isEqualTo("utsa");
    }
}
