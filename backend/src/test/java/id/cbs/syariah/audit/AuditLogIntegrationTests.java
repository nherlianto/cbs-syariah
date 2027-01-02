package id.cbs.syariah.audit;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.runAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.security.SystemActor;
import id.cbs.syariah.security.TenantScope;
import id.cbs.syariah.staff.InMemoryStaffAccounts;
import id.cbs.syariah.staff.StaffTokens;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Result;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Issue #6 end to end: staff directory actions and audit log reads are written to
 * {@code audit_record} in real Postgres, with row-level security and the application connected as
 * the non-owner {@value TestDatabase#APP_ROLE}, through the real security filter chain. Test data is
 * synthetic. Tenant A ({@code ujia}) and tenant B ({@code ujib}) have different business dates.
 */
@SpringBootTest
// MockMvc's own print of failed requests shows their Authorization header; it is test tooling, not
// the application's logging, so it is off here and the captured output is the application's alone.
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OutputCaptureExtension.class)
@Import({AuditLogIntegrationTests.Tokens.class, InMemoryStaffAccounts.Config.class})
class AuditLogIntegrationTests {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    static final String TENANT_A = "ujia";
    static final String TENANT_B = "ujib";
    static final StaffTokens TOKENS = new StaffTokens();
    /** The HQ actor sits at branch 002, so a record that took the subject's branch (001) would be wrong. */
    static final String HQ = TOKENS.bearer(TENANT_A, "ujia.hq", "002", "hq");
    /** Approves what HQ asks for, at another branch, and so is who the change is audited under. */
    static final String CHECKER = TOKENS.bearer(TENANT_A, "ujia.hq2", "001", "hq");
    static final String TELLER = TOKENS.bearer(TENANT_A, "ujia.teller", "001", "teller");
    static final String SUPERVISOR = TOKENS.bearer(TENANT_A, "ujia.spv", "001", "supervisor");
    static final String HQ_B = TOKENS.bearer(TENANT_B, "ujib.hq", "001", "hq");
    static final StaffUser STAFF_A = staff(TENANT_A, "ujia.hq", "002", StaffRole.HQ);
    static final StaffUser STAFF_B = staff(TENANT_B, "ujib.hq", "001", StaffRole.HQ);
    /** Not the wall-clock date, so code reading LocalDate.now() for the audit fails. */
    static final LocalDate BUSINESS_DATE = LocalDate.of(2020, 1, 2);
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

    @Autowired
    DSLContext dsl;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    ApplicationEventPublisher events;

    /** The table owner, which bypasses row-level security: for arranging and checking data only. */
    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        cleanUp();
        owner.execute("insert into branch (tenant_id, code, name) values"
                + " ('ujia', '001', 'Kantor Pusat A'), ('ujia', '002', 'Cabang Uji A'), ('ujib', '001', 'Kantor Pusat B')");
        owner.execute("insert into business_date (tenant_id, business_date) values ('ujia', ?), ('ujib', ?)",
                BUSINESS_DATE, BUSINESS_DATE_B);
    }

    @AfterEach
    void cleanUp() {
        owner.execute("grant insert on audit_record to " + TestDatabase.APP_ROLE);
        // TRUNCATE is the owner's only way to clear the append-only table; the application has no grant for it.
        owner.execute("truncate audit_record");
        for (var table : List.of("approval_request", "staff_member", "branch", "business_date")) {
            owner.execute("delete from " + table + " where tenant_id in ('ujia', 'ujib')");
        }
    }

    Result<Record> records(String tenantId) {
        return owner.fetch("select * from audit_record where tenant_id = ? order by id", tenantId);
    }

    long createStaffMember(String username, String email) throws Exception {
        approve(mvc.perform(post("/api/users").header("Authorization", HQ)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username": "%s", "fullName": "Staf Uji", "email": "%s", "branchCode": "001"}"""
                        .formatted(username, email))));
        return ((Number) owner.fetchValue("select id from staff_member where tenant_id = 'ujia' and email = ?", email)).longValue();
    }

    static long requestId(ResultActions asked) throws Exception {
        var answer = asked.andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(answer, "$.approvalRequestId")).longValue();
    }

    /** A second HQ Staff Member approves the change just asked for, which applies it. Returns the request's id. */
    long approve(ResultActions asked) throws Exception {
        long id = requestId(asked);
        mvc.perform(post("/api/approvals/{id}/approve", id).header("Authorization", CHECKER)).andExpect(status().isOk());
        return id;
    }

    /** A tenant's records about staff members, leaving out the Approval Requests themselves. */
    Result<Record> staffRecords(String tenantId) {
        return owner.fetch("select * from audit_record where tenant_id = ? and subject_type = 'STAFF_MEMBER' order by id", tenantId);
    }

    static AuditableAction action(String tenantId, String subjectType, String subjectId, Long approvalRequestId) {
        return new AuditableAction("UJI_DICATAT", subjectType, subjectId, tenantId, tenantId + ".hq", "001",
                BUSINESS_DATE, Instant.parse("2020-01-02T03:04:05.123456Z"),
                Map.of("nilai", "lama"), Map.of("nilai", "baru", "jumlah", 2), approvalRequestId);
    }

    /** A record written as the owner, to arrange listings with chosen dates. */
    void insertRecord(String tenantId, String action, String subjectType, String subjectId, LocalDate businessDate,
            Instant occurredAt) {
        owner.execute("insert into audit_record (tenant_id, username, branch_code, business_date, occurred_at, action,"
                        + " subject_type, subject_id) values (?, ?, '001', ?, ?::timestamptz, ?, ?, ?)",
                tenantId, tenantId + ".hq", businessDate, OffsetDateTime.ofInstant(occurredAt, ZoneOffset.UTC), action,
                subjectType, subjectId);
    }

    ResultActions listAs(String token, String... params) throws Exception {
        var request = get("/api/audit").header("Authorization", token);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request);
    }

    // AC1: every AuditableAction is saved, in the action's transaction

    @Test
    void everyStaffDirectoryActionIncludingViewsAndListingsIsSaved() throws Exception {
        Instant before = Instant.now().truncatedTo(ChronoUnit.MICROS);
        long id = createStaffMember("staf.uji01", "uji01@contoh.test");
        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ)).andExpect(status().isOk());
        long approval = approve(mvc.perform(put("/api/users/{id}", id).header("Authorization", HQ)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fullName": "Nama Baru", "email": "uji01@contoh.test", "branchCode": "002"}""")));
        mvc.perform(get("/api/users").header("Authorization", HQ)).andExpect(status().isOk());
        Instant after = Instant.now();

        var saved = staffRecords(TENANT_A);
        assertThat(saved.getValues("action", String.class)).containsExactly(
                "STAFF_MEMBER_CREATED", "STAFF_MEMBER_VIEWED", "STAFF_MEMBER_UPDATED", "STAFF_MEMBER_LISTED");
        assertThat(saved.getValues("subject_id", String.class))
                .containsExactly(String.valueOf(id), String.valueOf(id), String.valueOf(id), null);
        assertThat(saved).allSatisfy(r -> {
            assertThat(r.get("tenant_id", String.class)).isEqualTo(TENANT_A);
            boolean applied = List.of("STAFF_MEMBER_CREATED", "STAFF_MEMBER_UPDATED").contains(r.get("action", String.class));
            assertThat(r.get("username", String.class)).isEqualTo(applied ? "ujia.hq2" : "ujia.hq");
            assertThat(r.get("branch_code", String.class)).isEqualTo(applied ? "001" : "002");
            assertThat(r.get("business_date", LocalDate.class)).isEqualTo(BUSINESS_DATE);
            assertThat(r.get("occurred_at", OffsetDateTime.class).toInstant()).isBetween(before, after);
            assertThat(r.get("subject_type", String.class)).isEqualTo("STAFF_MEMBER");
            assertThat(r.get("approval_request_id") != null).isEqualTo(applied);
        });
        assertThat(saved.get(2).get("approval_request_id")).isEqualTo(approval);
        assertThat(records(TENANT_B)).isEmpty();
    }

    @Test
    void changesRecordTheStaffMemberBeforeAndAfter() throws Exception {
        long id = createStaffMember("staf.uji01", "uji01@contoh.test");
        approve(mvc.perform(put("/api/users/{id}", id).header("Authorization", HQ).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fullName": "Nama Baru", "email": "baru@contoh.test", "branchCode": "002"}""")));

        var created = owner.fetchSingle("select before is null as no_before, after->>'username' as username,"
                + " after->>'email' as email, after->>'status' as status from audit_record"
                + " where action = 'STAFF_MEMBER_CREATED'");
        assertThat(created.get("no_before", Boolean.class)).isTrue();
        assertThat(created.get("username", String.class)).isEqualTo("ujia.staf.uji01");
        assertThat(created.get("email", String.class)).isEqualTo("uji01@contoh.test");
        assertThat(created.get("status", String.class)).isEqualTo("ACTIVE");

        var updated = owner.fetchSingle("select before->>'fullName', before->>'email', before->>'branchCode',"
                + " after->>'fullName', after->>'email', after->>'branchCode' from audit_record"
                + " where action = 'STAFF_MEMBER_UPDATED'");
        assertThat(updated.intoList()).containsExactly(
                "Staf Uji", "uji01@contoh.test", "001", "Nama Baru", "baru@contoh.test", "002");

        var viewedOrListed = owner.fetch("select before, after from audit_record"
                + " where action in ('STAFF_MEMBER_VIEWED', 'STAFF_MEMBER_LISTED')");
        assertThat(viewedOrListed).allSatisfy(r -> assertThat(r.intoList()).containsOnlyNulls());
    }

    @Test
    void whenTheAuditWriteFailsTheActionFails() throws Exception {
        long id = createStaffMember("staf.uji01", "uji01@contoh.test");
        long other = createStaffMember("staf.uji03", "uji03@contoh.test");
        long pending = requestId(mvc.perform(put("/api/users/{id}", id).header("Authorization", HQ)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fullName": "Nama Lain", "email": "uji01@contoh.test", "branchCode": "001"}""")));
        owner.execute("revoke insert on audit_record from " + TestDatabase.APP_ROLE);

        assertThatThrownBy(() -> mvc.perform(post("/api/users").header("Authorization", HQ)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username": "staf.uji02", "fullName": "Staf Uji", "email": "uji02@contoh.test", "branchCode": "001"}""")))
                .rootCause().hasMessageContaining("permission denied for table audit_record");
        assertThatThrownBy(() -> mvc.perform(post("/api/approvals/{id}/approve", pending).header("Authorization", CHECKER)))
                .rootCause().hasMessageContaining("permission denied for table audit_record");
        assertThatThrownBy(() -> mvc.perform(put("/api/users/{id}", other).header("Authorization", HQ)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName": "Nama Baru", "email": "uji03@contoh.test", "branchCode": "001"}""")))
                .rootCause().hasMessageContaining("permission denied for table audit_record");
        assertThatThrownBy(() -> mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ)))
                .rootCause().hasMessageContaining("permission denied for table audit_record");
        assertThatThrownBy(() -> listAs(HQ))
                .rootCause().hasMessageContaining("permission denied for table audit_record");

        // The requests and the approval were rolled back with their audit records.
        assertThat(owner.fetch("select username || ':' || full_name from staff_member where tenant_id = 'ujia' order by id")
                        .getValues(0, String.class))
                .containsExactly("ujia.staf.uji01:Staf Uji", "ujia.staf.uji03:Staf Uji");
        assertThat(staffRecords(TENANT_A).getValues("action", String.class))
                .containsExactly("STAFF_MEMBER_CREATED", "STAFF_MEMBER_CREATED");
        assertThat(owner.fetch("select status from approval_request where tenant_id = 'ujia' order by id").getValues(0, String.class))
                .containsExactly("APPROVED", "APPROVED", "PENDING");
    }

    @Test
    void theRecordCommitsAndRollsBackWithTheActionsTransaction() {
        runAs(STAFF_A, () -> tx.executeWithoutResult(s -> {
            events.publishEvent(action(TENANT_A, "UJI", "1", null));
            s.setRollbackOnly();
        }));
        assertThat(records(TENANT_A)).isEmpty();

        runAs(STAFF_A, () -> tx.executeWithoutResult(s -> events.publishEvent(action(TENANT_A, "UJI", "2", null))));
        assertThat(records(TENANT_A).getValues("subject_id", String.class)).containsExactly("2");
    }

    @Test
    void publishingOutsideATransactionFailsRatherThanWriteSeparately() {
        assertThatThrownBy(() -> runAs(STAFF_A, () -> events.publishEvent(action(TENANT_A, "UJI", "1", null))))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(records(TENANT_A)).isEmpty();
    }

    // AC2: each record holds tenant, actor, branch, business date, timestamp, action, subject, before, after, approval

    @Test
    void aRecordHoldsEveryFieldOfTheAction() {
        runAs(STAFF_A, () -> tx.executeWithoutResult(s -> events.publishEvent(action(TENANT_A, "UJI", "9", 42L))));

        var r = owner.fetchSingle("select tenant_id, username, branch_code, business_date, occurred_at, action,"
                + " subject_type, subject_id, before::text, after->>'nilai', (after->>'jumlah')::int,"
                + " approval_request_id from audit_record");
        assertThat(r.get(0)).isEqualTo(TENANT_A);
        assertThat(r.get(1)).isEqualTo("ujia.hq");
        assertThat(r.get(2)).isEqualTo("001");
        assertThat(r.get(3, LocalDate.class)).isEqualTo(BUSINESS_DATE);
        assertThat(r.get(4, OffsetDateTime.class).toInstant()).isEqualTo(Instant.parse("2020-01-02T03:04:05.123456Z"));
        assertThat(r.get(5)).isEqualTo("UJI_DICATAT");
        assertThat(r.get(6)).isEqualTo("UJI");
        assertThat(r.get(7)).isEqualTo("9");
        assertThat(r.get(8, String.class)).isEqualTo("{\"nilai\": \"lama\"}");
        assertThat(r.get(9)).isEqualTo("baru");
        assertThat(r.get(10, Integer.class)).isEqualTo(2);
        assertThat(r.get(11, Long.class)).isEqualTo(42L);
    }

    /** Issue #21, C2: nobody is recorded as the system without acting as it. */
    @Test
    void onlyTheSystemItselfIsRecordedAsTheSystem() throws Exception {
        var bySystem = AuditableAction.bySystem(SystemActor.EOD, "UJI_DICATAT", "UJI", "9", TENANT_A, BUSINESS_DATE,
                Instant.parse("2020-01-02T03:04:05Z"), null, null);
        assertThatThrownBy(() -> runAs(STAFF_A, () -> tx.executeWithoutResult(s -> events.publishEvent(bySystem))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("EOD");

        tenantScope.runAsSystem(TENANT_A, SystemActor.EOD, () -> tx.executeWithoutResult(s -> events.publishEvent(bySystem)));

        listAs(HQ, "subjectType", "UJI").andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].username").value("EOD"))
                .andExpect(jsonPath("$.content[0].actorKind").value("SYSTEM"))
                .andExpect(jsonPath("$.content[0].branchCode").value(org.hamcrest.Matchers.nullValue()));
    }

    @Autowired
    TenantScope tenantScope;

    @Test
    void theApiReturnsEveryFieldOfARecord() throws Exception {
        runAs(STAFF_A, () -> tx.executeWithoutResult(s -> events.publishEvent(action(TENANT_A, "UJI", "9", 42L))));

        listAs(HQ, "subjectType", "UJI")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").isNumber())
                .andExpect(jsonPath("$.content[0].tenantId").value(TENANT_A))
                .andExpect(jsonPath("$.content[0].username").value("ujia.hq"))
                .andExpect(jsonPath("$.content[0].actorKind").value("STAFF"))
                .andExpect(jsonPath("$.content[0].branchCode").value("001"))
                .andExpect(jsonPath("$.content[0].businessDate").value("2020-01-02"))
                .andExpect(jsonPath("$.content[0].occurredAt").value("2020-01-02T03:04:05.123456Z"))
                .andExpect(jsonPath("$.content[0].action").value("UJI_DICATAT"))
                .andExpect(jsonPath("$.content[0].subjectType").value("UJI"))
                .andExpect(jsonPath("$.content[0].subjectId").value("9"))
                .andExpect(jsonPath("$.content[0].before.nilai").value("lama"))
                .andExpect(jsonPath("$.content[0].after.nilai").value("baru"))
                .andExpect(jsonPath("$.content[0].after.jumlah").value(2))
                .andExpect(jsonPath("$.content[0].approvalRequestId").value(42));
    }

    // AC3: append-only, tenant_id, forced RLS

    @Test
    void theApplicationRoleMayOnlyReadAndInsertAuditRecords() {
        var privileges = owner.fetchSingle("""
                select has_table_privilege(?, 'audit_record', 'SELECT'), has_table_privilege(?, 'audit_record', 'INSERT'),
                       has_table_privilege(?, 'audit_record', 'UPDATE'), has_table_privilege(?, 'audit_record', 'DELETE'),
                       has_table_privilege(?, 'audit_record', 'TRUNCATE'),
                       has_any_column_privilege(?, 'audit_record', 'UPDATE')""",
                TestDatabase.APP_ROLE, TestDatabase.APP_ROLE, TestDatabase.APP_ROLE, TestDatabase.APP_ROLE,
                TestDatabase.APP_ROLE, TestDatabase.APP_ROLE);

        assertThat(privileges.intoList()).containsExactly(true, true, false, false, false, false);
    }

    @Test
    void theApplicationCannotUpdateOrDeleteAuditRecords() {
        runAs(STAFF_A, () -> tx.executeWithoutResult(s -> events.publishEvent(action(TENANT_A, "UJI", "1", null))));

        assertThatThrownBy(() -> runAs(STAFF_A, () -> tx.executeWithoutResult(s ->
                        dsl.execute("update audit_record set action = 'DIUBAH'"))))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("permission denied");
        assertThatThrownBy(() -> runAs(STAFF_A, () -> tx.executeWithoutResult(s -> dsl.execute("delete from audit_record"))))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("permission denied");
        assertThatThrownBy(() -> runAs(STAFF_A, () -> tx.executeWithoutResult(s -> dsl.execute("truncate audit_record"))))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("permission denied");

        assertThat(records(TENANT_A).getValues("action", String.class)).containsExactly("UJI_DICATAT");
    }

    @Test
    void evenTheOwnerCannotUpdateOrDeleteAuditRecords() {
        insertRecord(TENANT_A, "UJI_DICATAT", "UJI", "1", BUSINESS_DATE, Instant.parse("2020-01-02T03:00:00Z"));

        assertThatThrownBy(() -> owner.execute("update audit_record set action = 'DIUBAH'"))
                .hasMessageContaining("audit_record is append-only");
        assertThatThrownBy(() -> owner.execute("delete from audit_record"))
                .hasMessageContaining("audit_record is append-only");

        assertThat(records(TENANT_A).getValues("action", String.class)).containsExactly("UJI_DICATAT");
    }

    @Test
    void theAuditTableHasATenantAndForcesRowLevelSecurity() {
        var table = owner.fetchSingle("""
                select c.relrowsecurity, c.relforcerowsecurity,
                       exists (select from pg_attribute a where a.attrelid = c.oid and a.attname = 'tenant_id'
                               and a.attnotnull and not a.attisdropped),
                       (select array_agg(p.polname) from pg_policy p where p.polrelid = c.oid)
                from pg_class c where c.oid = 'public.audit_record'::regclass""");

        assertThat(table.get(0, Boolean.class)).isTrue();
        assertThat(table.get(1, Boolean.class)).isTrue();
        assertThat(table.get(2, Boolean.class)).isTrue();
        assertThat(table.get(3, String[].class)).containsExactly("tenant_isolation");
    }

    @Test
    void theApiOffersNoWayToChangeOrRemoveRecords() throws Exception {
        insertRecord(TENANT_A, "UJI_DICATAT", "UJI", "1", BUSINESS_DATE, Instant.parse("2020-01-02T03:00:00Z"));
        long id = records(TENANT_A).get(0).get("id", Long.class);
        var json = MediaType.APPLICATION_JSON;

        mvc.perform(post("/api/audit").header("Authorization", HQ).contentType(json).content("{}"))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(put("/api/audit").header("Authorization", HQ).contentType(json).content("{}"))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/audit").header("Authorization", HQ)).andExpect(status().isMethodNotAllowed());
        mvc.perform(put("/api/audit/{id}", id).header("Authorization", HQ).contentType(json).content("{}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/audit/{id}", id).header("Authorization", HQ).contentType(json).content("{}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/audit/{id}", id).header("Authorization", HQ)).andExpect(status().isNotFound());

        assertThat(records(TENANT_A).getValues("action", String.class)).containsExactly("UJI_DICATAT");
    }

    // AC4: GET /api/audit

    @Test
    void listsNewestFirstInPages() throws Exception {
        insertRecord(TENANT_A, "A1", "UJI", "1", BUSINESS_DATE, Instant.parse("2020-01-02T01:00:00Z"));
        insertRecord(TENANT_A, "A3", "UJI", "1", BUSINESS_DATE, Instant.parse("2020-01-02T03:00:00Z"));
        insertRecord(TENANT_A, "A2", "UJI", "1", BUSINESS_DATE, Instant.parse("2020-01-02T02:00:00Z"));
        insertRecord(TENANT_A, "A4", "UJI", "1", BUSINESS_DATE, Instant.parse("2020-01-02T04:00:00Z"));
        insertRecord(TENANT_A, "A5", "UJI", "1", BUSINESS_DATE, Instant.parse("2020-01-02T05:00:00Z"));

        listAs(HQ, "page", "0", "size", "2")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].action").value(contains("A5", "A4")))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5));
        // The first listing is itself now the newest record.
        listAs(HQ, "subjectType", "UJI", "page", "1", "size", "2")
                .andExpect(jsonPath("$.content[*].action").value(contains("A3", "A2")))
                .andExpect(jsonPath("$.totalElements").value(5));
        listAs(HQ, "subjectType", "UJI", "page", "2", "size", "2")
                .andExpect(jsonPath("$.content[*].action").value(contains("A1")));
        listAs(HQ, "subjectType", "UJI", "page", "9", "size", "2")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(empty()))
                .andExpect(jsonPath("$.totalElements").value(5));
    }

    @Test
    void recordsWithTheSameTimestampAreNewestInsertFirst() throws Exception {
        var at = Instant.parse("2020-01-02T01:00:00Z");
        insertRecord(TENANT_A, "PERTAMA", "UJI", "1", BUSINESS_DATE, at);
        insertRecord(TENANT_A, "KEDUA", "UJI", "1", BUSINESS_DATE, at);

        listAs(HQ, "subjectType", "UJI").andExpect(jsonPath("$.content[*].action").value(contains("KEDUA", "PERTAMA")));
    }

    @Test
    void defaultsToTheFirstPageOfTwenty() throws Exception {
        for (int i = 0; i < 21; i++) {
            insertRecord(TENANT_A, "A" + i, "UJI", "1", BUSINESS_DATE, Instant.parse("2020-01-02T01:00:00Z").plusSeconds(i));
        }

        listAs(HQ)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.content.length()").value(20))
                .andExpect(jsonPath("$.totalElements").value(21));
    }

    @Test
    void filtersBySubjectTypeAndId() throws Exception {
        long first = createStaffMember("staf.uji01", "uji01@contoh.test");
        long second = createStaffMember("staf.uji02", "uji02@contoh.test");
        mvc.perform(get("/api/users/{id}", first).header("Authorization", HQ)).andExpect(status().isOk());
        insertRecord(TENANT_A, "LAIN", "LAIN", String.valueOf(first), BUSINESS_DATE, Instant.now());

        listAs(HQ, "subjectType", "STAFF_MEMBER", "subjectId", String.valueOf(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].action").value(contains("STAFF_MEMBER_VIEWED", "STAFF_MEMBER_CREATED")))
                .andExpect(jsonPath("$.content[*].subjectId").value(contains(String.valueOf(first), String.valueOf(first))))
                .andExpect(jsonPath("$.totalElements").value(2));
        listAs(HQ, "subjectType", "STAFF_MEMBER", "subjectId", String.valueOf(second))
                .andExpect(jsonPath("$.content[*].action").value(contains("STAFF_MEMBER_CREATED")));
        listAs(HQ, "subjectType", "STAFF_MEMBER")
                .andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void filtersByBusinessDateRangeInclusive() throws Exception {
        var at = Instant.parse("2020-01-10T01:00:00Z");
        insertRecord(TENANT_A, "HARI1", "UJI", "1", LocalDate.of(2020, 1, 1), at);
        insertRecord(TENANT_A, "HARI2", "UJI", "1", LocalDate.of(2020, 1, 2), at.plusSeconds(1));
        insertRecord(TENANT_A, "HARI3", "UJI", "1", LocalDate.of(2020, 1, 3), at.plusSeconds(2));
        insertRecord(TENANT_A, "HARI4", "UJI", "1", LocalDate.of(2020, 1, 4), at.plusSeconds(3));

        listAs(HQ, "subjectType", "UJI", "from", "2020-01-02", "to", "2020-01-03")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].action").value(contains("HARI3", "HARI2")));
        listAs(HQ, "subjectType", "UJI", "from", "2020-01-03")
                .andExpect(jsonPath("$.content[*].action").value(contains("HARI4", "HARI3")));
        listAs(HQ, "subjectType", "UJI", "to", "2020-01-01")
                .andExpect(jsonPath("$.content[*].action").value(contains("HARI1")));
        listAs(HQ, "subjectType", "UJI", "subjectId", "1", "from", "2020-01-04", "to", "2020-01-04")
                .andExpect(jsonPath("$.content[*].action").value(contains("HARI4")));
    }

    @Test
    void invalidFiltersOrPagingAre400ProblemDetails() throws Exception {
        for (var params : List.of(
                List.of("subjectId", "1"),
                List.of("subjectType", "U".repeat(65)),
                List.of("subjectType", "UJI", "subjectId", "1".repeat(65)),
                List.of("from", "2020-01-03", "to", "2020-01-02"),
                List.of("from", "kemarin"),
                List.of("size", "0"),
                List.of("size", "101"),
                List.of("page", "-1"),
                List.of("size", "abc"))) {
            listAs(HQ, params.toArray(String[]::new))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string("Content-Type", containsString("application/problem+json")))
                    .andExpect(jsonPath("$.status").value(400));
        }
        assertThat(records(TENANT_A)).as("a rejected request reads nothing").isEmpty();
    }

    @Test
    void filterErrorsNameTheField() throws Exception {
        listAs(HQ, "subjectId", "1").andExpect(jsonPath("$.errors.subjectType").exists());
        listAs(HQ, "subjectType", "", "subjectId", "1").andExpect(jsonPath("$.errors.subjectType").exists());
        listAs(HQ, "from", "2020-01-03", "to", "2020-01-02").andExpect(jsonPath("$.errors.to").exists());
        listAs(HQ, "subjectType", "U".repeat(65)).andExpect(jsonPath("$.errors.subjectType").exists());
        listAs(HQ, "subjectType", "UJI", "subjectId", "1".repeat(65)).andExpect(jsonPath("$.errors.subjectId").exists());
    }

    @Test
    void blankFiltersAreNoFilter() throws Exception {
        insertRecord(TENANT_A, "A1", "UJI", "1", BUSINESS_DATE, Instant.parse("2020-01-02T01:00:00Z"));
        insertRecord(TENANT_A, "A2", "LAIN", "2", BUSINESS_DATE, Instant.parse("2020-01-02T02:00:00Z"));

        listAs(HQ, "subjectType", " ", "subjectId", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].action").value(contains("A2", "A1")));
    }

    @Test
    void aPageFarPastTheEndIsEmptyNotAnError() throws Exception {
        insertRecord(TENANT_A, "A1", "UJI", "1", BUSINESS_DATE, Instant.parse("2020-01-02T01:00:00Z"));

        listAs(HQ, "page", String.valueOf(Integer.MAX_VALUE), "size", "100")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(empty()))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void pagingBoundariesAreAccepted() throws Exception {
        listAs(HQ, "page", "0", "size", "1").andExpect(status().isOk());
        listAs(HQ, "size", "100").andExpect(status().isOk());
        listAs(HQ, "subjectType", "U".repeat(64), "subjectId", "1".repeat(64)).andExpect(status().isOk());
    }

    @Test
    void onlyHqMayReadTheAuditLog() throws Exception {
        insertRecord(TENANT_A, "UJI_DICATAT", "UJI", "1", BUSINESS_DATE, Instant.parse("2020-01-02T03:00:00Z"));

        listAs(TELLER).andExpect(status().isForbidden()).andExpect(jsonPath("$.content").doesNotExist());
        listAs(SUPERVISOR).andExpect(status().isForbidden());
        // The role is checked before the parameters, so a non-HQ caller learns nothing from validation.
        listAs(TELLER, "size", "abc").andExpect(status().isForbidden());
        listAs(TELLER, "subjectId", "1").andExpect(status().isForbidden());
        listAs(TOKENS.platformOperatorBearer("platform.op1")).andExpect(status().isForbidden());
        mvc.perform(get("/api/audit")).andExpect(status().isUnauthorized());

        assertThat(records(TENANT_A).getValues("action", String.class)).containsExactly("UJI_DICATAT");
    }

    @Test
    void readingTheAuditLogIsItselfAudited() throws Exception {
        Instant before = Instant.now().truncatedTo(ChronoUnit.MICROS);
        listAs(HQ, "subjectType", "STAFF_MEMBER", "subjectId", "7", "from", "2020-01-01", "to", "2020-01-02")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(empty()));

        var read = records(TENANT_A);
        assertThat(read).singleElement().satisfies(r -> {
            assertThat(r.get("action", String.class)).isEqualTo("AUDIT_LOG_LISTED");
            assertThat(r.get("subject_type", String.class)).isEqualTo("AUDIT_LOG");
            assertThat(r.get("subject_id")).isNull();
            assertThat(r.get("username", String.class)).isEqualTo("ujia.hq");
            assertThat(r.get("branch_code", String.class)).isEqualTo("002");
            assertThat(r.get("business_date", LocalDate.class)).isEqualTo(BUSINESS_DATE);
            assertThat(r.get("occurred_at", OffsetDateTime.class).toInstant()).isBetween(before, Instant.now());
        });
        // What was searched for is kept, so the reader's interest is on record too.
        assertThat(owner.fetchSingle("select after->>'subjectType', after->>'subjectId', after->>'from', after->>'to',"
                        + " (after->>'page')::int, (after->>'size')::int from audit_record").intoList())
                .containsExactly("STAFF_MEMBER", "7", "2020-01-01", "2020-01-02", 0, 20);

        listAs(HQ).andExpect(jsonPath("$.content[*].action").value(contains("AUDIT_LOG_LISTED")));
        assertThat(records(TENANT_A)).hasSize(2);
    }

    // AC5: no passwords, tokens or secrets in records or logs

    @Test
    void bearerTokensAppearInNoRecordAndNoLog(CapturedOutput output) throws Exception {
        long id = createStaffMember("staf.uji01", "uji01@contoh.test");
        mvc.perform(get("/api/users/{id}", id).header("Authorization", HQ)).andExpect(status().isOk());
        listAs(HQ).andExpect(status().isOk());
        listAs(TELLER).andExpect(status().isForbidden());
        owner.execute("revoke insert on audit_record from " + TestDatabase.APP_ROLE);
        assertThatThrownBy(() -> listAs(HQ)).rootCause().hasMessageContaining("permission denied for table audit_record");

        String hqToken = HQ.substring("Bearer ".length());
        String tellerToken = TELLER.substring("Bearer ".length());
        var everyRecord = String.join("\n", owner.fetch("select a::text from audit_record a").getValues(0, String.class));
        assertThat(everyRecord).isNotBlank().doesNotContain(hqToken, tellerToken, "Bearer");
        // A JWT's signature is the part that matters; no fragment of it may be logged.
        assertThat(output.getAll()).doesNotContain(hqToken.substring(hqToken.lastIndexOf('.') + 1),
                tellerToken.substring(tellerToken.lastIndexOf('.') + 1));
    }

    @Test
    void secretsPublishedInBeforeOrAfterAreStoredRedacted() {
        runAs(STAFF_A, () -> tx.executeWithoutResult(s -> events.publishEvent(new AuditableAction(
                "UJI_DICATAT", "UJI", "1", TENANT_A, "ujia.hq", "001", BUSINESS_DATE, Instant.now(),
                Map.of("password", "rahasia-lama"), Map.of("clientSecret", "rahasia-baru", "fullName", "Staf Uji"), null))));

        var stored = owner.fetchSingle("select before::text, after::text from audit_record");
        assertThat(stored.get(0, String.class)).contains("[REDACTED]").doesNotContain("rahasia-lama");
        assertThat(stored.get(1, String.class)).contains("[REDACTED]", "Staf Uji").doesNotContain("rahasia-baru");
    }

    /** When the audit insert fails, neither the exception nor the log carries a published secret. */
    @Test
    void aSecretInAFailedAuditWriteReachesNoLog(CapturedOutput output) {
        owner.execute("revoke insert on audit_record from " + TestDatabase.APP_ROLE);

        assertThatThrownBy(() -> runAs(STAFF_A, () -> tx.executeWithoutResult(s -> events.publishEvent(new AuditableAction(
                        "UJI_DICATAT", "UJI", "1", TENANT_A, "ujia.hq", "001", BUSINESS_DATE, Instant.now(),
                        Map.of("password", "penanda-rahasia-lama"), Map.of("pin", "penanda-rahasia-baru"), null)))))
                .isInstanceOf(DataAccessException.class)
                .satisfies(e -> {
                    for (Throwable t = e; t != null; t = t.getCause()) {
                        assertThat(String.valueOf(t.getMessage())).doesNotContain("penanda-rahasia");
                    }
                });
        assertThat(output.getAll()).doesNotContain("penanda-rahasia");
    }

    /** A failed statement's error, which may be logged, does not carry the row's values from the server. */
    @Test
    void databaseErrorsCarryNoRowValues() {
        String insert = "insert into staff_member (username, full_name, email, branch_code, status, created_at, updated_at)"
                + " values (?, 'Staf Uji', ?, '001', 'ACTIVE', now(), now())";
        runAs(STAFF_A, () -> tx.executeWithoutResult(s -> dsl.execute(insert, "staf.uji01", "rahasia01@contoh.test")));

        assertThatThrownBy(() -> runAs(STAFF_A, () -> tx.executeWithoutResult(s ->
                        dsl.execute(insert, "staf.uji02", "RAHASIA01@contoh.test"))))
                .isInstanceOf(DataAccessException.class)
                .satisfies(e -> {
                    for (Throwable t = e; t != null; t = t.getCause()) {
                        assertThat(String.valueOf(t.getMessage())).doesNotContainIgnoringCase("rahasia01@contoh.test");
                    }
                })
                .rootCause().hasMessageContaining("staff_member_email_key");
    }

    /** Only a Platform Operator's record may have no branch (issue #12); the table enforces it too. */
    @Test
    void onlyAPlatformOperatorsRecordMayLackABranch() {
        runAs(STAFF_A, () -> tx.executeWithoutResult(s -> events.publishEvent(AuditableAction.byPlatformOperator(
                "UJI_DICATAT", "UJI", "1", TENANT_A, "platform.op1", BUSINESS_DATE, Instant.now(), null, null))));
        assertThat(records(TENANT_A)).singleElement().satisfies(r -> {
            assertThat(r.get("branch_code")).isNull();
            assertThat(r.get("actor_kind", String.class)).isEqualTo("PLATFORM_OPERATOR");
        });

        var refused = Map.of(
                "'STAFF', null", "audit_record_actor_branch_check",
                "'PLATFORM_OPERATOR', '001'", "audit_record_actor_branch_check",
                "'LAINNYA', null", "audit_record_actor_kind_check");
        refused.forEach((values, constraint) ->
            assertThatThrownBy(() -> owner.execute("insert into audit_record (tenant_id, username, actor_kind, branch_code,"
                    + " business_date, occurred_at, action, subject_type) values ('ujia', 'u', " + values
                    + ", date '2020-01-02', now(), 'X', 'Y')"))
                    .as(values).isInstanceOf(org.jooq.exception.DataAccessException.class)
                    .hasMessageContaining(constraint));
    }

    // AC6: tenant isolation

    @Test
    void anotherTenantCannotSeeTheRecords() throws Exception {
        long id = createStaffMember("staf.uji01", "uji01@contoh.test");

        listAs(HQ_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(empty()))
                .andExpect(jsonPath("$.totalElements").value(0));
        listAs(HQ_B, "subjectType", "STAFF_MEMBER", "subjectId", String.valueOf(id))
                .andExpect(jsonPath("$.content").value(empty()));
        int visibleToB = callAs(STAFF_B, () -> tx.execute(s -> dsl.fetchCount(DSL.table("audit_record"))));
        int visibleToBByTenant = callAs(STAFF_B, () -> tx.execute(s -> dsl.fetchCount(DSL.table("audit_record"),
                DSL.field("tenant_id").eq(TENANT_A))));

        assertThat(visibleToBByTenant).isZero();
        assertThat(visibleToB).as("only B's own two listings").isEqualTo(2);
        assertThat(records(TENANT_A).getValues("action", String.class))
                .containsExactlyInAnyOrder("APPROVAL_REQUEST_MADE", "APPROVAL_REQUEST_APPROVED", "STAFF_MEMBER_CREATED");
        assertThat(records(TENANT_B)).allSatisfy(r -> {
            assertThat(r.get("action", String.class)).isEqualTo("AUDIT_LOG_LISTED");
            assertThat(r.get("business_date", LocalDate.class)).isEqualTo(BUSINESS_DATE_B);
        });
    }

    @Test
    void anotherTenantCannotWriteRecordsForTheTenant() {
        assertThatThrownBy(() -> runAs(STAFF_B, () -> tx.executeWithoutResult(s ->
                        events.publishEvent(action(TENANT_A, "UJI", "1", null)))))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");
        assertThatThrownBy(() -> runAs(STAFF_B, () -> tx.executeWithoutResult(s -> dsl.execute(
                        "insert into audit_record (tenant_id, username, branch_code, business_date, occurred_at, action,"
                                + " subject_type) values ('ujia', 'palsu', '001', date '2020-01-02', now(), 'PALSU', 'UJI')"))))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");

        assertThat(records(TENANT_A)).isEmpty();
    }
}
