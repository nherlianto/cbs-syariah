package id.cbs.syariah.customer;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** What the database itself refuses, whatever the code does (issue #35, R2, R5, R11 to R13, R23). */
@SpringBootTest
class CustomerTableTests {

    static final StaffUser STAFF_A = staff("ujia", "ujia.hq1", "001", StaffRole.HQ);
    static final StaffUser STAFF_B = staff("ujib", "ujib.hq1", "001", StaffRole.HQ);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    DSLContext dsl;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    @AfterEach
    void cleanUp() {
        for (var table : new String[] {"customer_risk_level", "customer", "customer_counter"}) {
            owner.execute("delete from " + table + " where tenant_id in ('ujia', 'ujib')");
        }
    }

    static String customer(String tenant, String cifNumber, String nik) {
        return "insert into customer (tenant_id, cif_number, home_branch_code, nik, full_name, birth_date, birth_place, gender,"
                + " marital_status, nationality, mother_maiden_name, address_street, address_kelurahan, address_kecamatan, address_city,"
                + " address_province, address_postal_code, mobile_number, occupation, source_of_funds, yearly_income, purpose,"
                + " acts_for_self, pep_status, created_at, updated_at) values ('" + tenant + "', '" + cifNumber + "', '001', '" + nik + "',"
                + " 'Nasabah Uji', date '1980-01-01', 'Kota Uji', 'MALE', 'SINGLE', 'ID', 'Ibu Uji', 'Jalan Uji 1', 'Uji', 'Uji', 'Uji',"
                + " 'Uji', '00000', '080000000000', 'Uji', 'SALARY', 0, 'SAVING', true, 'NONE', now(), now())";
    }

    static String riskLevel(int sequence, String level, String pepStatus, String checker) {
        return "insert into customer_risk_level (cif_number, sequence, level, reason, pep_status, business_date, maker, checker,"
                + " approval_request_id, recorded_at) values ('0000000001', " + sequence + ", '" + level + "', 'Uji', '" + pepStatus
                + "', date '2020-01-02', 'ujia.teller1', '" + checker + "', 1, now())";
    }

    int as(StaffUser staff, String sql) {
        return callAs(staff, () -> tx.execute(s -> dsl.execute(sql)));
    }

    void oneCustomer() {
        as(STAFF_A, customer("ujia", "0000000001", "0001010101800001"));
    }

    @Test
    void aNikAndANumberAreUniqueWithinATenantOnly() {
        oneCustomer();

        assertThatThrownBy(() -> as(STAFF_A, customer("ujia", "0000000002", "0001010101800001")))
                .rootCause().hasMessageContaining("customer_nik_key");
        assertThatThrownBy(() -> as(STAFF_A, customer("ujia", "0000000001", "0001010101800002")))
                .rootCause().hasMessageContaining("customer_pkey");
        assertThatCode(() -> as(STAFF_B, customer("ujib", "0000000001", "0001010101800001"))).doesNotThrowAnyException();
    }

    @Test
    void aTenantCannotWriteAnothersCustomers() {
        oneCustomer();

        assertThatThrownBy(() -> as(STAFF_B, customer("ujia", "0000000002", "0001010101800002")))
                .rootCause().hasMessageContaining("row-level security");
        assertThat(as(STAFF_B, "update customer set full_name = 'Lain'")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"delete from customer", "truncate customer cascade", "update customer set cif_number = '0000000009'",
            "update customer set home_branch_code = '002'", "update customer set customer_type = 'INDIVIDUAL'",
            "update customer set created_at = now()", "update customer set tenant_id = 'ujib'",
            "delete from customer_risk_level", "truncate customer_risk_level", "update customer_risk_level set level = 'LOW'",
            "delete from customer_counter"})
    void theApplicationCannotDeleteACustomerOrRewriteItsHistory(String sql) {
        oneCustomer();
        as(STAFF_A, riskLevel(1, "LOW", "NONE", "ujia.spv1"));

        assertThatThrownBy(() -> as(STAFF_A, sql)).rootCause().hasMessageContaining("permission denied");
    }

    @Test
    void aPoliticallyExposedPersonCannotHaveALowerLevel() {
        oneCustomer();

        for (var pepStatus : new String[] {"PEP", "FAMILY_OR_ASSOCIATE"}) {
            assertThatThrownBy(() -> as(STAFF_A, riskLevel(1, "MEDIUM", pepStatus, "ujia.spv1")))
                    .rootCause().hasMessageContaining("customer_risk_level_pep_check");
        }
        assertThat(as(STAFF_A, riskLevel(1, "HIGH", "PEP", "ujia.hq1"))).isOne();
    }

    @Test
    void theMakerOfALevelCannotBeItsChecker() {
        oneCustomer();

        assertThatThrownBy(() -> as(STAFF_A, riskLevel(1, "LOW", "NONE", "ujia.teller1")))
                .rootCause().hasMessageContaining("customer_risk_level_checker_check");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "nik = '123'", "full_name = ' '", "nationality = 'MY'", "acts_for_self = false", "yearly_income = -1",
        "source_of_funds = 'OTHER'", "purpose_other = 'Umrah'", "current_street = 'Jalan Lain'", "employer_phone = '0210000000'",
        "mobile_number = 'abc'", "address_postal_code = '1'"})
    void malformedDataIsRefused(String change) {
        oneCustomer();

        assertThatThrownBy(() -> as(STAFF_A, "update customer set " + change)).rootCause().hasMessageContaining("check constraint");
    }
}
