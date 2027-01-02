package id.cbs.syariah.approval;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What the database itself refuses, whatever the code does (issue #5, R4, R14, R18, R19): direct SQL
 * as the application role, and as the tables' owner where the rule holds for every role.
 */
@SpringBootTest
class ApprovalRequestTableTests {

    static final StaffUser HQ_A = staff("ujia", "ujia.hq1", "001", StaffRole.HQ);
    static final StaffUser HQ_B = staff("ujib", "ujib.hq1", "001", StaffRole.HQ);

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
        owner.execute("delete from approval_request where tenant_id in ('ujia', 'ujib')");
        owner.execute("delete from approval_setting where tenant_id in ('ujia', 'ujib')");
    }

    static String insert(String tenant, String subject, String status) {
        return "insert into approval_request (tenant_id, kind, subject_type, subject_id, about_username, maker, maker_branch_code,"
                + " after, made_at, business_date, last_decision_date, status) values ('" + tenant + "', 'UJI_UBAH', 'UJI', '"
                + subject + "', 'ujia.staf', 'ujia.hq1', '001', '{\"nama\": \"Baru\"}', now(), date '2020-01-02',"
                + " date '2020-01-09', '" + status + "')";
    }

    /** As tenant A's staff member, through the application's own connection. */
    int asApplication(String sql) {
        return callAs(HQ_A, () -> tx.execute(s -> dsl.execute(sql)));
    }

    String status() {
        return (String) owner.fetchValue("select status from approval_request where tenant_id = 'ujia'");
    }

    @Test
    void theApplicationCanMakeAndDecideARequest() {
        asApplication(insert("ujia", "1", "PENDING"));
        int decided = asApplication("update approval_request set status = 'APPROVED', decided_by = 'ujia.hq2', decided_at = now()");

        assertThat(decided).isOne();
        assertThat(status()).isEqualTo("APPROVED");
    }

    @Test
    void theApplicationCannotDeleteARequest() {
        asApplication(insert("ujia", "1", "PENDING"));

        assertThatThrownBy(() -> asApplication("delete from approval_request"))
                .rootCause().hasMessageContaining("permission denied");
        assertThatThrownBy(() -> asApplication("truncate approval_request"))
                .rootCause().hasMessageContaining("permission denied");
    }

    @ParameterizedTest
    @ValueSource(strings = {"kind = 'LAIN'", "subject_type = 'LAIN'", "subject_id = '2'", "about_username = null", "branch_code = '001'",
            "maker = 'ujia.lain'", "maker_branch_code = '002'", "before = '{}'", "after = '{}'", "made_at = now() + interval '1 day'",
            "business_date = date '2020-01-01'", "last_decision_date = date '2030-01-01'"})
    void whatWasAskedCannotBeChangedByTheApplicationOrTheOwner(String change) {
        asApplication(insert("ujia", "1", "PENDING"));

        assertThatThrownBy(() -> asApplication("update approval_request set " + change))
                .rootCause().hasMessageContaining("permission denied");
        assertThatThrownBy(() -> owner.execute("update approval_request set " + change + " where tenant_id = 'ujia'"))
                .hasMessageContaining("cannot be changed");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "status = 'APPROVED', decided_by = 'ujia.hq2', decided_at = now()",
            "status = 'REJECTED', decided_by = 'ujia.hq2', decided_at = now(), reason = 'Salah'",
            "status = 'WITHDRAWN', decided_by = 'ujia.hq1', decided_at = now()",
            "status = 'EXPIRED', decided_at = now()"})
    void aDecidedRequestIsFinal(String decision) {
        asApplication(insert("ujia", "1", "PENDING"));
        asApplication("update approval_request set " + decision);

        assertThatThrownBy(() -> asApplication(
                        "update approval_request set status = 'PENDING', decided_by = null, decided_at = null, reason = null"))
                .rootCause().hasMessageContaining("already decided");
        assertThatThrownBy(() -> owner.execute(
                        "update approval_request set last_error = 'X', last_error_at = now() where tenant_id = 'ujia'"))
                .hasMessageContaining("already decided");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ujia.hq1", "ujia.staf"})
    void neitherTheMakerNorTheStaffMemberItIsAboutCanBeTheChecker(String checker) {
        asApplication(insert("ujia", "1", "PENDING"));

        assertThatThrownBy(() -> asApplication("update approval_request set status = 'APPROVED', decided_at = now(), decided_by = '"
                        + checker + "'"))
                .rootCause().hasMessageContaining("approval_request_checker_check");
        assertThatThrownBy(() -> asApplication("update approval_request set status = 'REJECTED', reason = 'Salah', decided_at = now(),"
                        + " decided_by = '" + checker + "'"))
                .rootCause().hasMessageContaining("approval_request_checker_check");
    }

    @Test
    void onlyTheMakerCanBeRecordedAsWithdrawing() {
        asApplication(insert("ujia", "1", "PENDING"));

        assertThatThrownBy(() -> asApplication(
                        "update approval_request set status = 'WITHDRAWN', decided_by = 'ujia.hq2', decided_at = now()"))
                .rootCause().hasMessageContaining("approval_request_withdrawn_check");
    }

    @Test
    void aDecisionNeedsItsDeciderAndARejectionItsReason() {
        asApplication(insert("ujia", "1", "PENDING"));

        assertThatThrownBy(() -> asApplication("update approval_request set status = 'APPROVED', decided_at = now()"))
                .rootCause().hasMessageContaining("approval_request_decided_by_check");
        assertThatThrownBy(() -> asApplication("update approval_request set status = 'APPROVED', decided_by = 'ujia.hq2'"))
                .rootCause().hasMessageContaining("approval_request_decided_at_check");
        assertThatThrownBy(() -> asApplication(
                        "update approval_request set status = 'REJECTED', decided_by = 'ujia.hq2', decided_at = now()"))
                .rootCause().hasMessageContaining("approval_request_reason_given_check");
    }

    @ParameterizedTest
    @ValueSource(strings = {"APPROVED", "REJECTED", "WITHDRAWN", "EXPIRED"})
    void aRequestCannotBeInsertedAlreadyDecided(String status) {
        assertThatThrownBy(() -> asApplication(insert("ujia", "1", status)))
                .rootCause().hasMessageContaining("must start as PENDING");
    }

    @Test
    void aSubjectHasOnePendingRequestPerTenant() {
        asApplication(insert("ujia", "1", "PENDING"));

        assertThatThrownBy(() -> asApplication(insert("ujia", "1", "PENDING")))
                .rootCause().hasMessageContaining("approval_request_pending_key");
        owner.execute(insert("ujib", "1", "PENDING"));
        asApplication(insert("ujia", "2", "PENDING"));
        asApplication("update approval_request set status = 'EXPIRED', decided_at = now() where subject_id = '1'");
        asApplication(insert("ujia", "1", "PENDING"));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 61})
    void theExpirySettingIsAtLeast1AndAtMost60Days(int refused) {
        String insert = "insert into approval_setting (tenant_id, expiry_business_days) values (?, ?)";

        assertThatThrownBy(() -> owner.execute(insert, "ujia", refused)).hasMessageContaining("expiry_business_days");
        owner.execute(insert, "ujia", 1);
        owner.execute(insert, "ujib", 60);
    }

    @Test
    void theLastDecisionDateCannotBeBeforeTheRequest() {
        String request = insert("ujia", "1", "PENDING");

        assertThatThrownBy(() -> asApplication(request.replace("2020-01-09", "2020-01-01")))
                .rootCause().hasMessageContaining("approval_request_dates_check");
        asApplication(request.replace("2020-01-09", "2020-01-02"));
    }

    @Test
    void theApplicationCannotChangeTheExpirySetting() {
        owner.execute("insert into approval_setting (tenant_id, expiry_business_days) values ('ujia', 5)");

        for (var sql : new String[] {"update approval_setting set expiry_business_days = 60", "delete from approval_setting",
                "insert into approval_setting (tenant_id, expiry_business_days) values ('ujib', 1)"}) {
            assertThatThrownBy(() -> asApplication(sql)).as(sql).rootCause().hasMessageContaining("permission denied");
        }
    }

    @Test
    void anotherTenantCanNeitherSeeNorWriteTheRequest() {
        asApplication(insert("ujia", "1", "PENDING"));

        int seen = callAs(HQ_B, () -> tx.execute(s -> dsl.fetchCount(org.jooq.impl.DSL.table("approval_request"))));
        int changed = callAs(HQ_B, () -> tx.execute(s -> dsl.execute(
                "update approval_request set status = 'EXPIRED', decided_at = now()")));
        assertThat(seen).isZero();
        assertThat(changed).isZero();
        assertThat(status()).isEqualTo("PENDING");
        assertThatThrownBy(() -> callAs(HQ_B, () -> tx.execute(s -> dsl.execute(insert("ujia", "2", "PENDING")))))
                .rootCause().hasMessageContaining("row-level security");
    }
}
