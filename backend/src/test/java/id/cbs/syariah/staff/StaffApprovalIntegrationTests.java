package id.cbs.syariah.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.TestDatabase;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Issue #5 for the staff kinds: creating and updating a Staff Member through an Approval Request, end
 * to end through the API, with Keycloak in memory. {@link KeycloakWriteThroughTests} covers the real
 * one. Test data is synthetic.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({StaffApprovalIntegrationTests.Tokens.class, InMemoryStaffAccounts.Config.class})
class StaffApprovalIntegrationTests {

    static final StaffTokens TOKENS = new StaffTokens();
    static final String MAKER = TOKENS.bearer("ujia", "ujia.hq1", "001", "hq");
    static final String CHECKER = TOKENS.bearer("ujia", "ujia.hq2", "002", "hq");
    /** The Staff Member most requests here are about, who also holds HQ. */
    static final String SUBJECT = TOKENS.bearer("ujia", "ujia.staf", "001", "hq");
    static final String TELLER = TOKENS.bearer("ujia", "ujia.teller1", "001", "teller");
    static final String HQ_B = TOKENS.bearer("ujib", "ujib.hq1", "001", "hq");

    @TestConfiguration
    static class Tokens {
        @Bean
        JwtDecoder jwtDecoder(List<OAuth2TokenValidator<Jwt>> staffValidators) {
            var decoder = TOKENS.decoder();
            var validators = new ArrayList<OAuth2TokenValidator<Jwt>>(staffValidators);
            validators.add(JwtValidators.createDefaultWithIssuer(StaffTokens.ISSUER));
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
            return decoder;
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    InMemoryStaffAccounts accounts;

    final DSLContext owner = TestDatabase.SHARED.owner();

    /** {@code ujia.staf}, in the directory and in Keycloak. */
    long staffId;

    @BeforeEach
    void setUp() {
        cleanUp();
        accounts.clear();
        owner.execute("insert into branch (tenant_id, code, name) values ('ujia', '001', 'Pusat A'), ('ujia', '002', 'Cabang A'),"
                + " ('ujib', '001', 'Pusat B')");
        owner.execute("insert into business_date (tenant_id, business_date) values ('ujia', ?), ('ujib', ?)",
                LocalDate.of(2020, 1, 2), LocalDate.of(2020, 1, 2));
        staffId = insertStaff("staf", "staf@contoh.test");
        accounts.accounts.put("ujia.staf", new InMemoryStaffAccounts.Account("ujia",
                new StaffAccounts.StaffAccount("ujia.staf", "Staf Uji", "staf@contoh.test", "001", Set.of())));
    }

    @AfterEach
    void cleanUp() {
        owner.execute("truncate audit_record");
        for (var table : List.of("approval_request", "staff_member", "branch", "business_date")) {
            owner.execute("delete from " + table + " where tenant_id in ('ujia', 'ujib')");
        }
    }

    long insertStaff(String name, String email) {
        return ((Number) owner.fetchValue("insert into staff_member (tenant_id, username, full_name, email, branch_code, status,"
                + " created_at, updated_at) values ('ujia', ?, 'Staf Uji', ?, '001', 'ACTIVE', now(), now()) returning id",
                "ujia." + name, email)).longValue();
    }

    ResultActions postCreate(String token, String username, String email) throws Exception {
        return mvc.perform(post("/api/users").header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content("""
                {"username": "%s", "fullName": "Staf Baru", "email": "%s", "branchCode": "001"}""".formatted(username, email)));
    }

    ResultActions putUpdate(String token, String fullName, String email, String branch) throws Exception {
        return mvc.perform(put("/api/users/{id}", staffId).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fullName": "%s", "email": "%s", "branchCode": "%s"}""".formatted(fullName, email, branch)));
    }

    static long id(ResultActions asked) throws Exception {
        var answer = asked.andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(answer, "$.approvalRequestId")).longValue();
    }

    long askForCreate() throws Exception {
        return id(postCreate(MAKER, "baru", "baru@contoh.test"));
    }

    long askForUpdate() throws Exception {
        return id(putUpdate(MAKER, "Nama Baru", "lain@contoh.test", "002"));
    }

    ResultActions act(String token, long id, String action) throws Exception {
        return mvc.perform(post("/api/approvals/{id}/" + action, id).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"Data salah\"}"));
    }

    ResultActions list(String token) throws Exception {
        return mvc.perform(get("/api/approvals").header("Authorization", token));
    }

    String requestStatus(long id) {
        return (String) owner.fetchValue("select status from approval_request where id = ?", id);
    }

    List<Object> staffRow() {
        return owner.fetchSingle("select full_name, email, branch_code from staff_member where id = ?", staffId).intoList();
    }

    int staffCount() {
        return owner.fetchCount(DSL.table("staff_member"), DSL.field("tenant_id").eq("ujia"));
    }

    void assertNothingChanged() {
        assertThat(staffRow()).containsExactly("Staf Uji", "staf@contoh.test", "001");
        assertThat(accounts.accounts).containsOnlyKeys("ujia.staf");
        assertThat(accounts.accounts.get("ujia.staf").account().email()).isEqualTo("staf@contoh.test");
        assertThat(owner.fetchCount(DSL.table("audit_record"), DSL.field("subject_type").eq("STAFF_MEMBER"))).isZero();
    }

    // R1: asking changes nothing; approving does

    @Test
    void aCreateIsAppliedOnlyWhenApproved() throws Exception {
        long id = askForCreate();

        assertThat(staffCount()).isOne();
        assertNothingChanged();

        act(CHECKER, id, "approve").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        assertThat(owner.fetchSingle("select full_name, email, branch_code, status from staff_member where username = 'ujia.baru'")
                .intoList()).containsExactly("Staf Baru", "baru@contoh.test", "001", "ACTIVE");
        assertThat(accounts.accounts.get("ujia.baru").account().email()).isEqualTo("baru@contoh.test");
    }

    @Test
    void anUpdateIsAppliedOnlyWhenApproved() throws Exception {
        long id = askForUpdate();

        assertNothingChanged();

        act(CHECKER, id, "approve").andExpect(status().isOk());
        assertThat(staffRow()).containsExactly("Nama Baru", "lain@contoh.test", "002");
        assertThat(accounts.accounts.get("ujia.staf").account().branchCode()).isEqualTo("002");
        assertThat(accounts.sessionsEnded).containsExactly("ujia.staf");
    }

    @ParameterizedTest
    @ValueSource(strings = {"reject", "withdraw"})
    void aRequestThatIsNotApprovedIsNeverApplied(String action) throws Exception {
        long id = askForUpdate();

        act(action.equals("withdraw") ? MAKER : CHECKER, id, action).andExpect(status().isOk());

        assertNothingChanged();
    }

    @Test
    void anUpdateThatChangesNothingStillMakesARequest() throws Exception {
        // Keycloak has drifted from the directory; the update writes the directory's values there again.
        accounts.accounts.put("ujia.staf", new InMemoryStaffAccounts.Account("ujia",
                new StaffAccounts.StaffAccount("ujia.staf", "Lain", "lain@contoh.test", "002", Set.of())));
        long id = id(putUpdate(MAKER, "Staf Uji", "staf@contoh.test", "001"));

        act(CHECKER, id, "approve").andExpect(status().isOk());

        assertThat(staffRow()).containsExactly("Staf Uji", "staf@contoh.test", "001");
        assertThat(accounts.accounts.get("ujia.staf").account())
                .isEqualTo(new StaffAccounts.StaffAccount("ujia.staf", "Staf Uji", "staf@contoh.test", "001", Set.of()));
    }

    // R3, R5: what the checker sees

    @Test
    void theCheckerSeesBeforeAndAfter() throws Exception {
        askForUpdate();

        list(CHECKER)
                .andExpect(jsonPath("$.content[0].kind").value("STAFF_MEMBER_UPDATE"))
                .andExpect(jsonPath("$.content[0].subjectType").value("STAFF_MEMBER"))
                .andExpect(jsonPath("$.content[0].subjectId").value("ujia.staf"))
                .andExpect(jsonPath("$.content[0].maker").value("ujia.hq1"))
                .andExpect(jsonPath("$.content[0].before.fullName").value("Staf Uji"))
                .andExpect(jsonPath("$.content[0].before.email").value("staf@contoh.test"))
                .andExpect(jsonPath("$.content[0].before.branchCode").value("001"))
                .andExpect(jsonPath("$.content[0].after.fullName").value("Nama Baru"))
                .andExpect(jsonPath("$.content[0].after.email").value("lain@contoh.test"))
                .andExpect(jsonPath("$.content[0].after.branchCode").value("002"));
    }

    @Test
    void aCreateHasNoBeforeAndCarriesTheTenantsPrefix() throws Exception {
        askForCreate();

        list(CHECKER)
                .andExpect(jsonPath("$.content[0].kind").value("STAFF_MEMBER_CREATE"))
                .andExpect(jsonPath("$.content[0].subjectId").value("ujia.baru"))
                .andExpect(jsonPath("$.content[0].before").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.content[0].after.username").value("ujia.baru"));
    }

    @Test
    void onlyHqAndNotTheSubjectSeeStaffRequests() throws Exception {
        int id = (int) askForUpdate();

        list(MAKER).andExpect(jsonPath("$.content[*].id").value(contains(id)));
        list(CHECKER).andExpect(jsonPath("$.content[*].id").value(contains(id)));
        for (var outsider : List.of(SUBJECT, TELLER, HQ_B)) {
            list(outsider).andExpect(status().isOk()).andExpect(jsonPath("$.content").value(empty()));
        }
    }

    // R7 and C1: who may check

    @ParameterizedTest
    @ValueSource(strings = {"approve", "reject"})
    void theMakerTheSubjectAndNonHqMayNotCheck(String action) throws Exception {
        long id = askForUpdate();

        for (var refused : List.of(MAKER, SUBJECT, TELLER)) {
            act(refused, id, action).andExpect(status().isForbidden());
        }
        act(HQ_B, id, action).andExpect(status().isNotFound());

        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertNothingChanged();
    }

    @Test
    void aStaffMemberMayAskForAChangeToTheirOwnEntryButSomeoneElseApprovesIt() throws Exception {
        long id = id(putUpdate(SUBJECT, "Nama Baru", "staf@contoh.test", "001"));

        act(SUBJECT, id, "approve").andExpect(status().isForbidden());
        act(CHECKER, id, "approve").andExpect(status().isOk());

        assertThat(staffRow()).containsExactly("Nama Baru", "staf@contoh.test", "001");
    }

    // R4: one Pending request per Staff Member

    @Test
    void aSecondRequestForTheSameStaffMemberIs409() throws Exception {
        askForUpdate();
        askForCreate();

        putUpdate(CHECKER, "Nama Lain", "staf@contoh.test", "001").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("pending")));
        postCreate(CHECKER, "ujia.baru", "beda@contoh.test").andExpect(status().isConflict());

        assertThat(owner.fetchCount(DSL.table("approval_request"))).isEqualTo(2);
    }

    // R11: the directory changed since the request

    @ParameterizedTest
    @ValueSource(strings = {"full_name = 'Lain'", "email = 'beda@contoh.test'", "branch_code = '002'", "status = 'INACTIVE'"})
    void anEntryThatChangedSinceIs409(String change) throws Exception {
        long id = askForUpdate();
        owner.execute("update staff_member set " + change + " where id = ?", staffId);
        var changed = staffRow();

        act(CHECKER, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RECORD_CHANGED"));

        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertThat(staffRow()).isEqualTo(changed);
        assertThat(accounts.accounts.get("ujia.staf").account().email()).isEqualTo("staf@contoh.test");
    }

    @Test
    void anEntryThatIsGoneIs409() throws Exception {
        long id = askForUpdate();
        owner.execute("delete from staff_member where id = ?", staffId);

        act(CHECKER, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RECORD_CHANGED"));
        assertThat(requestStatus(id)).isEqualTo("PENDING");
    }

    @Test
    void aUsernameOrEmailTakenSinceIs409() throws Exception {
        long sameUsername = id(postCreate(MAKER, "baru", "baru@contoh.test"));
        long sameEmail = id(postCreate(MAKER, "baru2", "lain@contoh.test"));
        long update = askForUpdate();
        insertStaff("baru", "pertama@contoh.test");
        insertStaff("kedua", "LAIN@contoh.test");

        for (long id : new long[] {sameUsername, sameEmail, update}) {
            act(CHECKER, id, "approve").andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value(id == sameUsername ? "USERNAME_TAKEN" : "EMAIL_TAKEN"))
                    .andExpect(jsonPath("$.detail").value(containsString("already exists")));
            assertThat(requestStatus(id)).isEqualTo("PENDING");
        }
        assertNothingChanged();
    }

    @Test
    void aBranchThatIsGoneIs409() throws Exception {
        long create = id(mvc.perform(post("/api/users").header("Authorization", MAKER).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username": "baru", "fullName": "Staf Baru", "email": "baru@contoh.test", "branchCode": "002"}""")));
        long update = askForUpdate();
        owner.execute("delete from branch where tenant_id = 'ujia' and code = '002'");

        for (long id : new long[] {create, update}) {
            act(CHECKER, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_LONGER_VALID"));
            assertThat(requestStatus(id)).isEqualTo("PENDING");
        }
        assertNothingChanged();
    }

    /** The other change commits after the directory's check, so only the database's unique key sees it. */
    @Test
    void anEmailTakenWhileApprovingIs409() throws Exception {
        long id = id(postCreate(MAKER, "baru", "lain@contoh.test"));

        approveDuring(id, "insert into staff_member (tenant_id, username, full_name, email, branch_code, status, created_at,"
                + " updated_at) values ('ujia', 'ujia.kedua', 'Staf Uji', 'lain@contoh.test', '001', 'ACTIVE', now(), now())")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_TAKEN"))
                .andExpect(jsonPath("$.detail").value(containsString("already exists")));

        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertNothingChanged();
    }

    @Test
    void anEntryThatChangesWhileApprovingIs409AndKeepsThatChange() throws Exception {
        long id = askForUpdate();

        approveDuring(id, "update staff_member set full_name = 'Lain' where username = 'ujia.staf'").andExpect(status().isConflict());

        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertThat(staffRow()).containsExactly("Lain", "staf@contoh.test", "001");
    }

    /** Approves while another transaction has made the change but not committed it, and commits once the approval waits for it. */
    ResultActions approveDuring(long id, String change) throws Exception {
        var executor = Executors.newSingleThreadExecutor();
        try {
            var approval = owner.transactionResult(other -> {
                other.dsl().execute(change);
                var waiting = executor.submit(() -> act(CHECKER, id, "approve"));
                awaitLockWait();
                return waiting;
            });
            return approval.get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    void awaitLockWait() throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            if ((Long) owner.fetchValue("select count(*) from pg_stat_activity where wait_event_type = 'Lock'") > 0) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("the approval never waited for the other change");
    }

    @Test
    void aUserKeycloakDoesNotHaveInTheTenantIs409() throws Exception {
        long id = askForUpdate();
        accounts.accounts.clear();

        act(CHECKER, id, "approve").andExpect(status().isConflict());

        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertThat(staffRow()).containsExactly("Staf Uji", "staf@contoh.test", "001");
    }

    // R12: Keycloak fails, then works

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void whenKeycloakFailsNothingIsAppliedAndApprovingAgainAppliesItOnce(boolean create) throws Exception {
        long id = create ? askForCreate() : askForUpdate();
        accounts.failNextCall = true;

        act(CHECKER, id, "approve").andExpect(status().isBadGateway());

        assertNothingChanged();
        assertThat(staffCount()).isOne();
        assertThat(owner.fetchSingle("select status, last_error from approval_request where id = ?", id).intoList())
                .containsExactly("PENDING", "KEYCLOAK_UNAVAILABLE");

        act(CHECKER, id, "approve").andExpect(status().isOk());
        act(CHECKER, id, "approve").andExpect(status().isConflict());
        assertThat(staffCount()).isEqualTo(create ? 2 : 1);
        assertThat(owner.fetchCount(DSL.table("audit_record"), DSL.field("subject_type").eq("STAFF_MEMBER"))).isOne();
    }

    // R17: the change's own audit record

    @Test
    void theChangeIsAuditedUnderTheCheckerWithTheRequestsId() throws Exception {
        long create = askForCreate();
        long update = askForUpdate();
        act(CHECKER, create, "approve").andExpect(status().isOk());
        act(CHECKER, update, "approve").andExpect(status().isOk());

        var records = owner.fetch("select action, username, branch_code, approval_request_id from audit_record"
                + " where subject_type = 'STAFF_MEMBER' order by id");
        assertThat(records.map(r -> r.intoList())).containsExactly(
                List.of("STAFF_MEMBER_CREATED", "ujia.hq2", "002", create),
                List.of("STAFF_MEMBER_UPDATED", "ujia.hq2", "002", update));
        assertThat(owner.fetch("select username from audit_record where action = 'APPROVAL_REQUEST_MADE'").getValues(0, String.class))
                .containsOnly("ujia.hq1");
    }

    /** Only the change's own audit record fails, after the approval's was written. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void whenTheChangesAuditRecordCannotBeWrittenTheApprovalRollsBack(boolean create) throws Exception {
        long id = create ? askForCreate() : askForUpdate();
        owner.execute("alter table audit_record add constraint uji_no_staff check (subject_type <> 'STAFF_MEMBER')");
        try {
            assertThatThrownBy(() -> act(CHECKER, id, "approve")).rootCause().hasMessageContaining("uji_no_staff");
        } finally {
            owner.execute("alter table audit_record drop constraint uji_no_staff");
        }

        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertThat(staffCount()).isOne();
        assertNothingChanged();
        assertThat(owner.fetchCount(DSL.table("audit_record"), DSL.field("action").eq("APPROVAL_REQUEST_APPROVED"))).isZero();
    }

    // R19: isolation

    @Test
    void bothTenantsCanHaveARequestForTheSameName() throws Exception {
        askForCreate();
        long b = id(postCreate(HQ_B, "baru", "baru@contoh.test"));

        assertThat(owner.fetchSingle("select tenant_id, subject_id from approval_request where id = ?", b).intoList())
                .containsExactly("ujib", "ujib.baru");
    }
}
