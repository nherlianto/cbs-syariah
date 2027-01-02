package id.cbs.syariah.businessdate;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.callAsPlatformOperator;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.security.TenantScope;
import java.time.LocalDate;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** The business date is one row per tenant (ADR 0008 amending ADR 0006). Test data is synthetic. */
@SpringBootTest
class BusinessDatesTests {

    static final StaffUser STAFF_A = staff("ujia", "ujia.teller1", "001", StaffRole.TELLER);
    static final StaffUser STAFF_B = staff("ujib", "ujib.teller1", "001", StaffRole.TELLER);
    static final LocalDate DATE_A = LocalDate.of(2020, 1, 2);
    static final LocalDate DATE_B = LocalDate.of(2021, 6, 30);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    BusinessDates businessDates;

    @Autowired
    TenantScope tenantScope;

    @Autowired
    DSLContext dsl;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    @AfterEach
    void cleanUp() {
        owner.execute("delete from business_date where tenant_id in ('ujia', 'ujib')");
    }

    void writeAs(StaffUser staff, String sql, Object... bindings) {
        callAs(staff, () -> tx.execute(s -> dsl.execute(sql, bindings)));
    }

    @Test
    void todayIsTheCurrentTenantsBusinessDate() {
        writeAs(STAFF_A, "insert into business_date (business_date) values (?)", DATE_A);
        writeAs(STAFF_B, "insert into business_date (business_date) values (?)", DATE_B);

        assertThat(callAs(STAFF_A, businessDates::today)).isEqualTo(DATE_A);
        assertThat(callAs(STAFF_B, businessDates::today)).isEqualTo(DATE_B);
    }

    @Test
    void theRowWrittenUnderATenantBelongsToThatTenant() {
        writeAs(STAFF_A, "insert into business_date (business_date) values (?)", DATE_A);

        assertThat(owner.fetchValue("select tenant_id from business_date where business_date = ?", DATE_A)).isEqualTo("ujia");
    }

    @Test
    void anotherTenantCannotReadIt() {
        writeAs(STAFF_A, "insert into business_date (business_date) values (?)", DATE_A);

        assertThatThrownBy(() -> callAs(STAFF_B, businessDates::today)).isInstanceOf(IllegalStateException.class);
        int visible = callAs(STAFF_B, () -> tx.execute(s -> dsl.fetchCount(org.jooq.impl.DSL.table("business_date"))));
        assertThat(visible).isZero();
    }

    @Test
    void anotherTenantCannotChangeIt() {
        writeAs(STAFF_A, "insert into business_date (business_date) values (?)", DATE_A);

        int updated = callAs(STAFF_B, () -> tx.execute(s -> dsl.execute(
                "update business_date set business_date = ? where tenant_id = 'ujia'", DATE_B)));
        int deleted = callAs(STAFF_B, () -> tx.execute(s -> dsl.execute("delete from business_date where tenant_id = 'ujia'")));

        assertThat(updated).isZero();
        assertThat(deleted).isZero();
        assertThat(callAs(STAFF_A, businessDates::today)).isEqualTo(DATE_A);
    }

    @Test
    void anotherTenantCannotWriteARowForIt() {
        assertThatThrownBy(() -> writeAs(STAFF_B,
                        "insert into business_date (tenant_id, business_date) values ('ujia', ?)", DATE_B))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");
        writeAs(STAFF_B, "insert into business_date (business_date) values (?)", DATE_B);
        assertThatThrownBy(() -> writeAs(STAFF_B, "update business_date set tenant_id = 'ujia'"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");

        assertThat(owner.fetchCount(org.jooq.impl.DSL.table("business_date"), org.jooq.impl.DSL.field("tenant_id").eq("ujia")))
                .isZero();
    }

    // Issue #16: "no tenant" and "no business date yet" are told apart

    @Test
    void withoutATenantFindFails() {
        writeAs(STAFF_A, "insert into business_date (business_date) values (?)", DATE_A);

        assertThatThrownBy(businessDates::find).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", businessDates::find))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void findIsEmptyForATenantWithNoBusinessDate() {
        writeAs(STAFF_A, "insert into business_date (business_date) values (?)", DATE_A);

        assertThat(callAs(STAFF_A, businessDates::find)).contains(DATE_A);
        assertThat(callAs(STAFF_B, businessDates::find)).isEmpty();
    }

    @Test
    void insideAScopeTodayIsThatTenantsBusinessDate() {
        writeAs(STAFF_A, "insert into business_date (business_date) values (?)", DATE_A);
        writeAs(STAFF_B, "insert into business_date (business_date) values (?)", DATE_B);

        assertThat(tenantScope.callInTenant("ujia", businessDates::today)).isEqualTo(DATE_A);
        assertThat(tenantScope.callInTenant("ujib", businessDates::today)).isEqualTo(DATE_B);
    }

    @Test
    void withoutATenantThereIsNoBusinessDate() {
        writeAs(STAFF_A, "insert into business_date (business_date) values (?)", DATE_A);

        assertThatThrownBy(businessDates::today).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1", businessDates::today))
                .isInstanceOf(IllegalStateException.class);
    }
}
