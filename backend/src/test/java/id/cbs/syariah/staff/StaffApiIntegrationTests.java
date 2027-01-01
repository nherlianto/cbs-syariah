package id.cbs.syariah.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.TestStaff;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Issues #2 and #11 end to end: real Postgres with row-level security, real Flyway migrations, the
 * application connected as a non-owner role, and the real security filter chain with signed bearer
 * tokens. Test data is synthetic. Tenant A ({@code ujia}) has branches 001 and 002, tenant B
 * ({@code ujib}) only 001; each has its own business date.
 */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import({StaffApiIntegrationTests.Tokens.class, InMemoryStaffAccounts.Config.class})
class StaffApiIntegrationTests {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    static final String TENANT_A = "ujia";
    static final String TENANT_B = "ujib";
    static final StaffTokens TOKENS = new StaffTokens();
    /** The HQ actor sits at branch 002; members are created at 001, so the audit must use the actor's. */
    static final String HQ = TOKENS.bearer(TENANT_A, "ujia.hq", "002", "hq");
    /** Approves what HQ asks for, and so is who the change is audited under. */
    static final String CHECKER = TOKENS.bearer(TENANT_A, "ujia.hq2", "002", "hq");
    static final String TELLER = TOKENS.bearer(TENANT_A, "ujia.teller", "001", "teller");
    static final String HQ_B = TOKENS.bearer(TENANT_B, "ujib.hq", "001", "hq");
    static final String CHECKER_B = TOKENS.bearer(TENANT_B, "ujib.hq2", "001", "hq");
    /** Not the wall-clock date, so code reading LocalDate.now() for the audit fails. */
    static final LocalDate BUSINESS_DATE = LocalDate.of(2020, 1, 2);
    /** Tenant B's date differs, so reading another tenant's business date fails. */
    static final LocalDate BUSINESS_DATE_B = LocalDate.of(2021, 6, 30);

    @TestConfiguration
    static class Tokens {
        /** Replaces Boot's issuer-uri decoder: issuer, expiry, audience, and the staff validator bean. */
        @Bean
        JwtDecoder jwtDecoder(List<OAuth2TokenValidator<Jwt>> staffValidators) {
            var decoder = TOKENS.decoder();
            var validators = new ArrayList<OAuth2TokenValidator<Jwt>>(staffValidators);
            validators.add(JwtValidators.createDefaultWithIssuer(StaffTokens.ISSUER));
            validators.add(new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                    aud -> aud != null && aud.contains("cbs-api")));
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
            return decoder;
        }
    }

    @Autowired
    MockMvc mvc;

    /** The table owner, which bypasses row-level security: for arranging and checking data only. */
    final DSLContext owner = TestDatabase.SHARED.owner();

    @Autowired
    DSLContext dsl;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    ApplicationEvents events;

    /** Stands in for Keycloak; KeycloakWriteThroughTests covers the real write-through. */
    @Autowired
    InMemoryStaffAccounts accounts;

    @BeforeEach
    void setUp() {
        cleanUp();
        accounts.clear();
        owner.execute("insert into branch (tenant_id, code, name) values"
                + " ('ujia', '001', 'Kantor Pusat A'), ('ujia', '002', 'Cabang Uji A'), ('ujib', '001', 'Kantor Pusat B')");
        owner.execute("insert into business_date (tenant_id, business_date) values ('ujia', ?), ('ujib', ?)",
                BUSINESS_DATE, BUSINESS_DATE_B);
    }

    @AfterEach
    void cleanUp() {
        for (var table : List.of("approval_request", "staff_member", "branch", "business_date")) {
            owner.execute("delete from " + table + " where tenant_id in ('ujia', 'ujib')");
        }
    }

    /** Tenant A's staff members. */
    int staffCount() {
        return staffCount(TENANT_A);
    }

    int staffCount(String tenantId) {
        return owner.fetchCount(DSL.table("staff_member"), DSL.field("tenant_id").eq(tenantId));
    }

    static String body(String username, String fullName, String email, String branchCode) {
        return """
                {"username": %s, "fullName": %s, "email": %s, "branchCode": %s}"""
                .formatted(json(username), json(fullName), json(email), json(branchCode));
    }

    static String changes(String fullName, String email, String branchCode) {
        return """
                {"fullName": %s, "email": %s, "branchCode": %s}"""
                .formatted(json(fullName), json(email), json(branchCode));
    }

    static String json(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    ResultActions postAs(String token, String json) throws Exception {
        return mvc.perform(post("/api/users").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    ResultActions putAs(String token, Object id, String json) throws Exception {
        return mvc.perform(put("/api/users/{id}", id).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    long create(String username, String email) throws Exception {
        return createAs(HQ, username, email);
    }

    long createAs(String token, String username, String email) throws Exception {
        boolean inA = token.equals(HQ);
        approve(postAs(token, body(username, "Staf Uji", email, "001")), inA ? CHECKER : CHECKER_B);
        return idOf(inA ? TENANT_A : TENANT_B, username);
    }

    /** A second HQ Staff Member approves the change just asked for, which applies it. */
    void approve(ResultActions asked, String checker) throws Exception {
        var answer = asked.andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(answer, "$.approvalRequestId")).longValue();
        mvc.perform(post("/api/approvals/{id}/approve", id).header("Authorization", checker)).andExpect(status().isOk());
    }

    /** The id of a tenant's member, by the username without the tenant's prefix. */
    long idOf(String tenantId, String username) {
        return ((Number) owner.fetchValue("select id from staff_member where tenant_id = ? and username = ?", tenantId,
                tenantId + "." + username)).longValue();
    }

    /** What was published about staff members, leaving out the Approval Requests themselves. */
    List<AuditableAction> staffActions() {
        return events.stream(AuditableAction.class).filter(a -> a.subjectType().equals("STAFF_MEMBER")).toList();
    }

    int requestCount() {
        return owner.fetchCount(DSL.table("approval_request"), DSL.field("tenant_id").in(TENANT_A, TENANT_B));
    }

    // AC1

    @Test
    void aCreatedUserIsActiveOnceApproved() throws Exception {
        approve(postAs(HQ, body("staf.uji01", "Staf Uji Satu", "uji01@contoh.test", "001")), CHECKER);
        long id = idOf(TENANT_A, "staf.uji01");

        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.username").value("ujia.staf.uji01"))
                .andExpect(jsonPath("$.fullName").value("Staf Uji Satu"))
                .andExpect(jsonPath("$.email").value("uji01@contoh.test"))
                .andExpect(jsonPath("$.branchCode").value("001"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void statusCannotBeChosenOnCreate() throws Exception {
        approve(postAs(HQ, """
                        {"username": "staf.uji01", "fullName": "Staf Uji", "email": "uji01@contoh.test",
                         "branchCode": "001", "status": "INACTIVE"}"""), CHECKER);
        long id = idOf(TENANT_A, "staf.uji01");

        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    // AC2

    @Test
    void duplicateUsernameIs409() throws Exception {
        create("staf.uji01", "uji01@contoh.test");

        postAs(HQ, body("staf.uji01", "Staf Uji", "lain@contoh.test", "001"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors.username").exists());
        assertThat(staffCount()).isEqualTo(1);
        assertThat(requestCount()).as("only the first").isEqualTo(1);
    }

    @Test
    void duplicateEmailIs409EvenInDifferentCase() throws Exception {
        create("staf.uji01", "uji01@contoh.test");

        postAs(HQ, body("staf.uji02", "Staf Uji", "UJI01@Contoh.Test", "001"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors.email").exists());
        assertThat(staffCount()).isEqualTo(1);
        assertThat(requestCount()).as("only the first").isEqualTo(1);
    }

    @Test
    void updatingToAnotherUsersEmailIs409() throws Exception {
        create("staf.uji01", "uji01@contoh.test");
        long second = create("staf.uji02", "uji02@contoh.test");

        putAs(HQ, second, changes("Staf Uji", "uji01@contoh.test", "001"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors.email").exists());
        assertThat(requestCount()).as("requests made, all approved").isEqualTo(2);
    }

    /**
     * Guards the race between the service's pre-check and the insert: the database rejects the
     * duplicate with the constraint names {@link StaffErrorHandler#duplicateField} maps to fields.
     */
    @Test
    void theDatabaseRejectsDuplicateUsernamesWithTheNamedConstraint() {
        insertRow("staf.uji01", "uji01@contoh.test");

        assertThatThrownBy(() -> insertRow("staf.uji01", "lain@contoh.test"))
                .isInstanceOf(DuplicateKeyException.class)
                .satisfies(e -> assertThat(StaffErrorHandler.duplicateField(e)).contains("username"));
    }

    @Test
    void theDatabaseRejectsDuplicateEmailsIgnoringCaseWithTheNamedConstraint() {
        insertRow("staf.uji01", "uji01@contoh.test");

        assertThatThrownBy(() -> insertRow("staf.uji02", "UJI01@contoh.test"))
                .isInstanceOf(DuplicateKeyException.class)
                .satisfies(e -> assertThat(StaffErrorHandler.duplicateField(e)).contains("email"));
    }

    void insertRow(String username, String email) {
        insertRow(TENANT_A, username, email);
    }

    /** Inserts through the application's own connection, in a transaction of that tenant. */
    void insertRow(String tenantId, String username, String email) {
        TestStaff.runAs(TestStaff.staff(tenantId, tenantId + ".hq", "001", StaffRole.HQ), () -> tx.execute(s -> dsl.execute(
                "insert into staff_member (username, full_name, email, branch_code, status, created_at, updated_at)"
                        + " values (?, 'Staf Uji', ?, '001', 'ACTIVE', now(), now())", username, email)));
    }

    @Test
    void theDatabaseAllowsTheSameUsernameAndEmailInAnotherTenant() {
        insertRow(TENANT_A, "staf.uji01", "uji01@contoh.test");
        insertRow(TENANT_B, "staf.uji01", "UJI01@contoh.test");

        assertThat(staffCount(TENANT_A)).isOne();
        assertThat(staffCount(TENANT_B)).isOne();
    }

    // AC3

    @Test
    void invalidEmailIs400WithFieldError() throws Exception {
        postAs(HQ, body("staf.uji01", "Staf Uji", "bukan-email", "001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists());
        assertThat(staffCount()).isZero();
        assertThat(requestCount()).isZero();
    }

    @Test
    void unknownBranchIs400WithFieldError() throws Exception {
        postAs(HQ, body("staf.uji01", "Staf Uji", "uji01@contoh.test", "999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.branchCode").exists());
        assertThat(staffCount()).isZero();
        assertThat(requestCount()).isZero();
    }

    @Test
    void missingFieldsAre400WithFieldErrors() throws Exception {
        postAs(HQ, body(null, " ", "uji01@contoh.test", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.username").exists())
                .andExpect(jsonPath("$.errors.fullName").exists())
                .andExpect(jsonPath("$.errors.branchCode").exists());
        assertThat(staffCount()).isZero();
        assertThat(requestCount()).isZero();
    }

    @Test
    void usernamesNotInKeycloakFormAre400() throws Exception {
        postAs(HQ, body("Staf.Uji01", "Staf Uji", "uji01@contoh.test", "001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.username").exists());
        postAs(HQ, body("staf.uji01 ", "Staf Uji", "uji01@contoh.test", "001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.username").exists());
        assertThat(staffCount()).isZero();
        assertThat(requestCount()).isZero();
    }

    @Test
    void valuesAtTheColumnLimitsAreStoredAndOneOverIs400() throws Exception {
        String user64 = "u".repeat(64 - "ujia.".length()); // 64 with the tenant prefix
        String name200 = "n".repeat(200);
        String domain248 = "a".repeat(63) + "." + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(56);
        String email254 = "uji01@" + domain248;

        postAs(HQ, body(user64 + "u", "Staf Uji", "uji01@contoh.test", "001"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.username").exists());
        postAs(HQ, body(user64, name200 + "n", "uji01@contoh.test", "001"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.fullName").exists());
        postAs(HQ, body(user64, name200, "uji012@" + domain248, "001"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.email").exists());
        postAs(HQ, body(user64, name200, email254, "1".repeat(11)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.branchCode").exists());
        assertThat(staffCount()).isZero();

        approve(postAs(HQ, body(user64, name200, email254, "001")), CHECKER);
        assertThat(owner.fetchSingle("select username, full_name, email from staff_member where tenant_id = 'ujia'").intoList())
                .containsExactly("ujia." + user64, name200, email254);
    }

    @Test
    void invalidEmailOrUnknownBranchOnUpdateIs400() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");

        putAs(HQ, id, changes("Staf Uji", "bukan-email", "001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists());
        putAs(HQ, id, changes("Staf Uji", "uji01@contoh.test", "999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.branchCode").exists());

        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ))
                .andExpect(jsonPath("$.email").value("uji01@contoh.test"))
                .andExpect(jsonPath("$.branchCode").value("001"));
        assertThat(requestCount()).as("requests made, all approved").isEqualTo(1);
    }

    // AC4

    @Test
    void listPagesInIdOrder() throws Exception {
        for (int i = 1; i <= 5; i++) {
            create("staf.uji0" + i, "uji0" + i + "@contoh.test");
        }

        mvc.perform(get("/api/users").param("page", "1").param("size", "2").header("Authorization", HQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].username").value(contains("ujia.staf.uji03", "ujia.staf.uji04")))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5));

        mvc.perform(get("/api/users").param("page", "10").param("size", "2").header("Authorization", HQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(empty()))
                .andExpect(jsonPath("$.totalElements").value(5));
    }

    @Test
    void listFiltersByStatus() throws Exception {
        create("staf.uji01", "uji01@contoh.test");
        long inactive = create("staf.uji02", "uji02@contoh.test");
        create("staf.uji03", "uji03@contoh.test");
        owner.update(DSL.table("staff_member"))
                .set(DSL.field("status"), "INACTIVE")
                .where(DSL.field("id").eq(inactive))
                .execute();

        mvc.perform(get("/api/users").param("status", "INACTIVE").header("Authorization", HQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].username").value(contains("ujia.staf.uji02")))
                .andExpect(jsonPath("$.totalElements").value(1));

        mvc.perform(get("/api/users").param("status", "ACTIVE").header("Authorization", HQ))
                .andExpect(jsonPath("$.content[*].username").value(contains("ujia.staf.uji01", "ujia.staf.uji03")))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void listDefaultsToFirstPageOfTwenty() throws Exception {
        create("staf.uji01", "uji01@contoh.test");

        mvc.perform(get("/api/users").header("Authorization", HQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void pagingBoundariesAreAccepted() throws Exception {
        create("staf.uji01", "uji01@contoh.test");
        create("staf.uji02", "uji02@contoh.test");

        mvc.perform(get("/api/users").param("page", "0").param("size", "1").header("Authorization", HQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].username").value(contains("ujia.staf.uji01")));
        mvc.perform(get("/api/users").param("size", "100").header("Authorization", HQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void invalidPagingOrStatusIs400ProblemDetail() throws Exception {
        for (var params : List.of(List.of("size", "0"), List.of("size", "101"), List.of("page", "-1"),
                List.of("status", "DELETED"), List.of("size", "abc"))) {
            mvc.perform(get("/api/users").param(params.get(0), params.get(1)).header("Authorization", HQ))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string("Content-Type", containsString("application/problem+json")))
                    .andExpect(jsonPath("$.status").value(400));
        }
    }

    // AC5

    @Test
    void unknownIdIs404() throws Exception {
        mvc.perform(get("/api/users/{id}", 999_999).header("Authorization", HQ))
                .andExpect(status().isNotFound());
        putAs(HQ, 999_999, changes("Staf Uji", "uji01@contoh.test", "001"))
                .andExpect(status().isNotFound());
        assertThat(requestCount()).as("requests made, all approved").isEqualTo(0);
    }

    @Test
    void nonNumericIdIs400() throws Exception {
        mvc.perform(get("/api/users/{id}", "abc").header("Authorization", HQ))
                .andExpect(status().isBadRequest());
    }

    // AC6

    @Test
    void putUpdatesNameEmailAndBranchOnly() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");
        var longAgo = OffsetDateTime.parse("2020-01-01T00:00:00Z");
        owner.execute("update staff_member set created_at = ?::timestamptz, updated_at = ?::timestamptz where id = ?", longAgo, longAgo, id);

        approve(putAs(HQ, id, """
                        {"fullName": "Nama Baru", "email": "baru@contoh.test", "branchCode": "002",
                         "status": "INACTIVE"}"""), CHECKER);

        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ))
                .andExpect(jsonPath("$.username").value("ujia.staf.uji01"))
                .andExpect(jsonPath("$.fullName").value("Nama Baru"))
                .andExpect(jsonPath("$.email").value("baru@contoh.test"))
                .andExpect(jsonPath("$.branchCode").value("002"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        var timestamps = owner.fetchSingle("select created_at, updated_at from staff_member where id = ?", id);
        assertThat(timestamps.get(0, OffsetDateTime.class)).isEqualTo(longAgo);
        assertThat(timestamps.get(1, OffsetDateTime.class)).isAfter(longAgo);
    }

    @Test
    void putCannotChangeUsername() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");

        putAs(HQ, id, body("staf.lain", "Nama Baru", "uji01@contoh.test", "001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.username").exists());

        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ))
                .andExpect(jsonPath("$.username").value("ujia.staf.uji01"))
                .andExpect(jsonPath("$.fullName").value("Staf Uji"));
        assertThat(requestCount()).as("requests made, all approved").isEqualTo(1);
    }

    @Test
    void putMayRepeatTheCurrentUsername() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");

        approve(putAs(HQ, id, body("staf.uji01", "Nama Baru", "uji01@contoh.test", "001")), CHECKER);

        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ))
                .andExpect(jsonPath("$.fullName").value("Nama Baru"));
    }

    // Authorization (admin = HQ role)

    @Test
    void nonHqStaffAreForbiddenAndChangeNothing() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");

        mvc.perform(get("/api/users").header("Authorization", TELLER)).andExpect(status().isForbidden());
        mvc.perform(get("/api/users/{id}", id).header("Authorization", TELLER)).andExpect(status().isForbidden());
        postAs(TELLER, body("staf.uji02", "Staf Uji", "uji02@contoh.test", "001")).andExpect(status().isForbidden());
        putAs(TELLER, id, changes("Nama Baru", "uji01@contoh.test", "001")).andExpect(status().isForbidden());

        assertThat(staffCount()).isEqualTo(1);
        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ))
                .andExpect(jsonPath("$.fullName").value("Staf Uji"));
        assertThat(requestCount()).as("requests made, all approved").isEqualTo(1);
    }

    /** The role check comes before validation, so non-HQ staff learn nothing from field errors. */
    @Test
    void nonHqStaffGet403EvenForInvalidRequests() throws Exception {
        postAs(TELLER, body("Bukan Valid", " ", "bukan-email", "999"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors").doesNotExist());
        putAs(TELLER, 1, "{not json").andExpect(status().isForbidden());
        mvc.perform(get("/api/users").param("size", "0").header("Authorization", TELLER))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/users/{id}", "abc").header("Authorization", TELLER))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousRequestsAreUnauthorized() throws Exception {
        mvc.perform(get("/api/users")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/{id}", 1)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/users").contentType(MediaType.APPLICATION_JSON)
                        .content(body("staf.uji01", "Staf Uji", "uji01@contoh.test", "001")))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/users/{id}", 1).contentType(MediaType.APPLICATION_JSON)
                        .content(changes("Staf Uji", "uji01@contoh.test", "001")))
                .andExpect(status().isUnauthorized());
        assertThat(staffCount()).isZero();
    }

    @Test
    void tokensForAnotherAudienceAreRejected() throws Exception {
        // Sanity check of the test decoder, which mirrors production's cbs-api audience rule.
        mvc.perform(get("/api/users").header("Authorization", TOKENS.bearerForAudience("other-api", TENANT_A, "ujia.hq", "002", "hq")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void platformOperatorsAreForbiddenAndSeeNothing() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");
        var operator = TOKENS.platformOperatorBearer("platform.op1");

        mvc.perform(get("/api/users").header("Authorization", operator)).andExpect(status().isForbidden());
        mvc.perform(get("/api/users/{id}", id).header("Authorization", operator)).andExpect(status().isForbidden());
        postAs(operator, body("staf.uji02", "Staf Uji", "uji02@contoh.test", "001")).andExpect(status().isForbidden());
        putAs(operator, id, changes("Nama Baru", "uji01@contoh.test", "001")).andExpect(status().isForbidden());

        assertThat(staffCount()).isOne();
        assertThat(requestCount()).as("only the create above").isOne();
        assertThat(staffActions()).extracting(AuditableAction::action)
                .containsExactly("STAFF_MEMBER_CREATED");
    }

    @Test
    void tokensWithoutATenantAreUnauthorized() throws Exception {
        var noTenant = TOKENS.bearer(null, "ujia.hq", "002", "hq");

        mvc.perform(get("/api/users").header("Authorization", noTenant)).andExpect(status().isUnauthorized());
        postAs(noTenant, body("staf.uji01", "Staf Uji", "uji01@contoh.test", "001")).andExpect(status().isUnauthorized());
        assertThat(staffCount(TENANT_A) + staffCount(TENANT_B)).isZero();
    }

    // Tenancy (issue #11): tenant B can neither read nor write tenant A's staff

    @Test
    void anotherTenantsHqCannotSeeTheMember() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");

        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ_B))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/users").header("Authorization", HQ_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(empty()))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void anotherTenantsHqCannotUpdateTheMember() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");

        putAs(HQ_B, id, changes("Diambil Alih", "diambil@contoh.test", "001"))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ))
                .andExpect(jsonPath("$.fullName").value("Staf Uji"))
                .andExpect(jsonPath("$.email").value("uji01@contoh.test"));
        assertThat(owner.fetchValue("select tenant_id from staff_member where id = ?", id)).isEqualTo(TENANT_A);
        assertThat(requestCount()).as("requests made, all approved").isEqualTo(1);
    }

    /** Row-level security on staff_member itself, below the API: tenant B's transactions cannot touch A's rows. */
    @Test
    void anotherTenantCannotWriteTheMembersRows() {
        insertRow(TENANT_A, "staf.uji01", "uji01@contoh.test");
        insertRow(TENANT_B, "staf.uji02", "uji02@contoh.test");
        var staffB = TestStaff.staff(TENANT_B, "ujib.hq", "001", StaffRole.HQ);

        assertThatThrownBy(() -> TestStaff.runAs(staffB, () -> tx.execute(s -> dsl.execute(
                        "insert into staff_member (tenant_id, username, full_name, email, branch_code, status, created_at, updated_at)"
                                + " values ('ujia', 'staf.palsu', 'Palsu', 'palsu@contoh.test', '001', 'ACTIVE', now(), now())"))))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");
        assertThatThrownBy(() -> TestStaff.runAs(staffB, () -> tx.execute(s -> dsl.execute(
                        "update staff_member set tenant_id = 'ujia' where username = 'staf.uji02'"))))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");
        int updated = TestStaff.callAs(staffB, () -> tx.execute(s -> dsl.execute(
                "update staff_member set full_name = 'Diambil' where tenant_id = 'ujia'")));
        int deleted = TestStaff.callAs(staffB, () -> tx.execute(s -> dsl.execute(
                "delete from staff_member where tenant_id = 'ujia'")));

        assertThat(updated).isZero();
        assertThat(deleted).isZero();
        assertThat(staffCount(TENANT_A)).isOne();
        assertThat(owner.fetchValue("select full_name from staff_member where tenant_id = 'ujia'")).isEqualTo("Staf Uji");
        assertThat(owner.fetchValue("select tenant_id from staff_member where username = 'staf.uji02'")).isEqualTo(TENANT_B);
    }

    @Test
    void membersAreCreatedInTheCallersTenantWhateverTheBodySays() throws Exception {
        approve(postAs(HQ, """
                        {"username": "staf.uji01", "fullName": "Staf Uji", "email": "uji01@contoh.test",
                         "branchCode": "001", "tenantId": "ujib", "tenant_id": "ujib", "tenant": "ujib"}"""), CHECKER);
        long id = idOf(TENANT_A, "staf.uji01");

        assertThat(owner.fetchValue("select tenant_id from staff_member where id = ?", id)).isEqualTo(TENANT_A);
        assertThat(staffCount(TENANT_B)).isZero();
    }

    @Test
    void usernamesAndEmailsAreUniquePerTenantOnly() throws Exception {
        long a = create("staf.uji01", "uji01@contoh.test");
        long b = createAs(HQ_B, "staf.uji01", "uji01@contoh.test");

        assertThat(b).isNotEqualTo(a);
        mvc.perform(get("/api/users").header("Authorization", HQ_B))
                .andExpect(jsonPath("$.content[*].id").value(contains((int) b)));
        postAs(HQ_B, body("staf.uji01", "Staf Uji", "lain@contoh.test", "001"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors.username").exists());
    }

    @Test
    void branchCodesAreCheckedAgainstTheCallersTenant() throws Exception {
        // Branch 002 exists only in tenant A.
        postAs(HQ_B, body("staf.uji01", "Staf Uji", "uji01@contoh.test", "002"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.branchCode").exists());
        assertThat(staffCount(TENANT_B)).isZero();
    }

    @Test
    void theAuditUsesTheCallersTenantAndBusinessDate() throws Exception {
        createAs(HQ_B, "staf.uji01", "uji01@contoh.test");

        assertThat(staffActions()).singleElement().satisfies(a -> {
            assertThat(a.tenantId()).isEqualTo(TENANT_B);
            assertThat(a.username()).as("the checker applied it").isEqualTo("ujib.hq2");
            assertThat(a.businessDate()).isEqualTo(BUSINESS_DATE_B);
        });
    }

    // Audit (CLAUDE.md: every action, with user, branch, business date, timestamp)

    @Test
    void actionsArePublishedForTheAuditLog() throws Exception {
        Instant before = Instant.now();
        long id = create("staf.uji01", "uji01@contoh.test");
        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ)).andExpect(status().isOk());
        approve(putAs(HQ, id, changes("Nama Baru", "uji01@contoh.test", "001")), CHECKER);
        mvc.perform(get("/api/users").header("Authorization", HQ)).andExpect(status().isOk());
        Instant after = Instant.now();

        var audited = staffActions();
        assertThat(audited).extracting(AuditableAction::action).containsExactly(
                "STAFF_MEMBER_CREATED", "STAFF_MEMBER_VIEWED", "STAFF_MEMBER_UPDATED", "STAFF_MEMBER_LISTED");
        assertThat(audited).extracting(AuditableAction::subjectId)
                .containsExactly(String.valueOf(id), String.valueOf(id), String.valueOf(id), null);
        assertThat(audited).allSatisfy(a -> {
            assertThat(a.subjectType()).isEqualTo("STAFF_MEMBER");
            assertThat(a.tenantId()).isEqualTo(TENANT_A);
            boolean applied = a.action().equals("STAFF_MEMBER_CREATED") || a.action().equals("STAFF_MEMBER_UPDATED");
            assertThat(a.username()).isEqualTo(applied ? "ujia.hq2" : "ujia.hq");
            assertThat(a.branchCode()).isEqualTo("002");
            assertThat(a.businessDate()).isEqualTo(BUSINESS_DATE);
            assertThat(a.occurredAt()).isBetween(before, after);
        });
    }

    @Test
    void errorResponsesAreProblemDetails() throws Exception {
        mvc.perform(get("/api/users/{id}", 999_999).header("Authorization", HQ))
                .andExpect(header().string("Content-Type", containsString("application/problem+json")))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.instance").value(endsWith("/api/users/999999")));
    }
}
