package id.cbs.syariah.approval;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.security.SystemActor;
import id.cbs.syariah.security.TenantScope;
import id.cbs.syariah.staff.StaffTokens;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Issue #5: the rules every kind shares, through two kinds that exist only here. Approving
 * {@code UJI_UBAH} (checked by HQ) renames branch 001, which shows whether the change was applied and
 * committed; {@code UJI_AKUNTANSI} is checked by ACCOUNTING. Test data is synthetic.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(ApprovalIntegrationTests.Config.class)
class ApprovalIntegrationTests {

    static final StaffTokens TOKENS = new StaffTokens();
    /** Thursday 2 January 2020, so the fifth business day after it is Thursday 9 January. */
    static final LocalDate MADE_ON = LocalDate.of(2020, 1, 2);
    static final LocalDate LAST_DAY = LocalDate.of(2020, 1, 9);

    static final StaffUser MAKER = staff("ujia", "ujia.hq1", "002", StaffRole.HQ);
    static final StaffUser CHECKER = staff("ujia", "ujia.hq2", "001", StaffRole.HQ);
    static final StaffUser SUBJECT = staff("ujia", "ujia.hq3", "001", StaffRole.HQ);
    static final StaffUser TELLER = staff("ujia", "ujia.teller1", "001", StaffRole.TELLER);
    static final StaffUser ACCOUNTANT = staff("ujia", "ujia.akun1", "001", StaffRole.ACCOUNTING);
    static final StaffUser HQ_B = staff("ujib", "ujib.hq1", "001", StaffRole.HQ);

    /** Renames branch 001 to the value asked for, then runs {@link #afterApplying}, which may fail. */
    static class RenameHandler implements ApprovalHandler {
        final DSLContext dsl;
        volatile Runnable afterApplying = () -> {};
        volatile ApprovalRequest received;
        volatile int calls;

        RenameHandler(DSLContext dsl) {
            this.dsl = dsl;
        }

        @Override
        public String kind() {
            return "UJI_UBAH";
        }

        @Override
        public boolean mayCheck(StaffUser staff) {
            return staff.hasRole(StaffRole.HQ);
        }

        @Override
        public synchronized void apply(ApprovalRequest request, StaffUser checker) {
            calls++;
            received = request;
            dsl.execute("update branch set name = ? where code = '001'", request.after().get("nama"));
            afterApplying.run();
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        RenameHandler renameHandler(DSLContext dsl) {
            return new RenameHandler(dsl);
        }

        @Bean
        ApprovalHandler accountingHandler() {
            return new ApprovalHandler() {
                @Override
                public String kind() {
                    return "UJI_AKUNTANSI";
                }

                @Override
                public boolean mayCheck(StaffUser staff) {
                    return staff.hasRole(StaffRole.ACCOUNTING);
                }

                @Override
                public void apply(ApprovalRequest request, StaffUser checker) {}
            };
        }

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
    Approvals approvals;

    @Autowired
    ApprovalDecisions decisions;

    @Autowired
    RenameHandler handler;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        cleanUp();
        handler.afterApplying = () -> {};
        handler.calls = 0;
        owner.execute("insert into branch (tenant_id, code, name) values ('ujia', '001', 'Lama'), ('ujia', '002', 'Cabang'),"
                + " ('ujib', '001', 'Lama B')");
        owner.execute("insert into business_date (tenant_id, business_date) values ('ujia', ?), ('ujib', ?)", MADE_ON, MADE_ON);
    }

    @AfterEach
    void cleanUp() {
        owner.execute("truncate audit_record");
        for (var table : List.of("approval_request", "approval_setting", "branch", "business_date")) {
            owner.execute("delete from " + table + " where tenant_id in ('ujia', 'ujib')");
        }
    }

    // Helpers

    static NewApprovalRequest rename(String subjectId) {
        return new NewApprovalRequest("UJI_UBAH", "UJI", subjectId, SUBJECT.username(), Map.of("nama", "Lama"),
                Map.of("nama", "Baru"));
    }

    static NewApprovalRequest accounting(String subjectId) {
        return new NewApprovalRequest("UJI_AKUNTANSI", "UJI", subjectId, null, null, Map.of("nilai", "x"));
    }

    long make(NewApprovalRequest request, StaffUser maker) {
        return callAs(maker, () -> tx.execute(s -> approvals.request(request, maker)));
    }

    long make() {
        return make(rename("1"), MAKER);
    }

    static String bearer(StaffUser staff) {
        return TOKENS.bearer(staff.tenantId(), staff.username(), staff.branchCode(),
                staff.roles().stream().map(r -> r.name().toLowerCase()).toArray(String[]::new));
    }

    ResultActions act(StaffUser staff, long id, String action) throws Exception {
        var request = post("/api/approvals/{id}/" + action, id).header("Authorization", bearer(staff));
        if (action.equals("reject")) {
            request.contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"Data salah\"}");
        }
        return mvc.perform(request);
    }

    ResultActions list(StaffUser staff, String... params) throws Exception {
        var request = get("/api/approvals").header("Authorization", bearer(staff));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request);
    }

    Record row(long id) {
        return owner.fetchSingle("select * from approval_request where id = ?", id);
    }

    String statusOf(long id) {
        return row(id).get("status", String.class);
    }

    String branchName() {
        return (String) owner.fetchValue("select name from branch where tenant_id = 'ujia' and code = '001'");
    }

    List<String> audited() {
        return owner.fetch("select action from audit_record order by id").getValues(0, String.class);
    }

    /** Who the one expiry is audited under, its request, and whether it is marked automatic. */
    List<Object> expiryRecord() {
        return owner.fetchSingle("select username, approval_request_id, (after->>'automatic')::boolean from audit_record"
                + " where action = 'APPROVAL_REQUEST_EXPIRED'").intoList();
    }

    void businessDate(LocalDate date) {
        owner.execute("update business_date set business_date = ? where tenant_id = 'ujia'", date);
    }

    /** Waits until some session in the database waits for another's lock. */
    void awaitLockWait() {
        for (int i = 0; i < 200; i++) {
            if ((Long) owner.fetchValue("select count(*) from pg_stat_activity where wait_event_type = 'Lock'") > 0) {
                return;
            }
            sleep();
        }
        throw new AssertionError("no session waited for a lock");
    }

    static void sleep() {
        try {
            Thread.sleep(25);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    // R3: what a request holds

    @Test
    void aRequestHoldsWhoAskedForWhatAndWhen() {
        var before = Instant.now();
        long id = make();

        var row = row(id);
        assertThat(row.get("tenant_id")).isEqualTo("ujia");
        assertThat(row.get("kind")).isEqualTo("UJI_UBAH");
        assertThat(row.get("subject_type")).isEqualTo("UJI");
        assertThat(row.get("subject_id")).isEqualTo("1");
        assertThat(row.get("about_username")).isEqualTo("ujia.hq3");
        assertThat(row.get("maker")).isEqualTo("ujia.hq1");
        assertThat(row.get("maker_branch_code")).isEqualTo("002");
        assertThat(row.get("before").toString()).contains("Lama");
        assertThat(row.get("after").toString()).contains("Baru");
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("business_date", LocalDate.class)).isEqualTo(MADE_ON);
        assertThat(row.get("made_at", OffsetDateTime.class).toInstant()).isBetween(before.minusMillis(1), Instant.now());
        assertThat(List.of("decided_by", "decided_at", "reason", "last_error")).allSatisfy(c -> assertThat(row.get(c)).isNull());
        assertThat(branchName()).as("not applied").isEqualTo("Lama");
    }

    @Test
    void aRequestThatCreatesSomethingHasNoBefore() throws Exception {
        long id = make(accounting("1"), MAKER);

        assertThat(row(id).get("before")).isNull();
        list(ACCOUNTANT).andExpect(jsonPath("$.content[0].before").value(org.hamcrest.Matchers.nullValue()));
    }

    // R4: one Pending request per subject

    @Test
    void aSubjectHasOnePendingRequest() throws Exception {
        long first = make();

        assertThatThrownBy(() -> make(rename("1"), CHECKER)).isInstanceOf(PendingApprovalExistsException.class);
        make(rename("2"), MAKER);

        act(MAKER, first, "withdraw").andExpect(status().isOk());
        make();
    }

    @Test
    void ofTwoRequestsMadeAtOnceOneIsRefused() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var made = new CountDownLatch(1);
        try {
            // The first is made but not committed until the second waits for it on the unique index.
            var first = executor.submit(() -> callAs(MAKER, () -> tx.execute(s -> {
                long id = approvals.request(rename("1"), MAKER);
                made.countDown();
                awaitLockWait();
                return id;
            })));
            assertThat(made.await(10, TimeUnit.SECONDS)).isTrue();
            var second = executor.submit(() -> make(rename("1"), CHECKER));

            assertThat(first.get(20, TimeUnit.SECONDS)).isPositive();
            assertThatThrownBy(() -> second.get(20, TimeUnit.SECONDS)).cause().isInstanceOf(PendingApprovalExistsException.class);
        } finally {
            executor.shutdownNow();
        }
        assertThat(owner.fetchCount(DSL.table("approval_request"))).isOne();
    }

    @Test
    void anOverdueRequestIsExpiredToMakeWayForANewOne() {
        long first = make();
        businessDate(LAST_DAY.plusDays(1));

        long second = make(rename("1"), CHECKER);

        assertThat(statusOf(first)).isEqualTo("EXPIRED");
        assertThat(statusOf(second)).isEqualTo("PENDING");
        assertThat(audited()).containsExactly("APPROVAL_REQUEST_MADE", "APPROVAL_REQUEST_EXPIRED", "APPROVAL_REQUEST_MADE");
        assertThat(expiryRecord()).containsExactly("ujia.hq2", first, true);
    }

    // R5: listing

    @Test
    void theListShowsWhatTheCallerMayCheckAndWhatTheyMade() throws Exception {
        int first = (int) make(rename("1"), MAKER);
        int second = (int) make(accounting("2"), TELLER);

        list(MAKER).andExpect(status().isOk()).andExpect(jsonPath("$.content[*].id").value(contains(first)));
        list(CHECKER).andExpect(jsonPath("$.content[*].id").value(contains(first)));
        list(TELLER).andExpect(jsonPath("$.content[*].id").value(contains(second)));
        list(ACCOUNTANT).andExpect(jsonPath("$.content[*].id").value(contains(second)));
        // HQ, so may check the kind, but the request is about them.
        list(SUBJECT).andExpect(jsonPath("$.content").value(empty())).andExpect(jsonPath("$.totalElements").value(0));
        list(staff("ujia", "ujia.teller2", "001", StaffRole.TELLER))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").value(empty()));
    }

    @Test
    void theStaffMemberARequestIsAboutSeesItIfTheyMadeIt() throws Exception {
        int id = (int) make(rename("1"), SUBJECT);

        list(SUBJECT).andExpect(jsonPath("$.content[*].id").value(contains(id)));
    }

    @Test
    void anEntryShowsTheWholeRequest() throws Exception {
        long id = make();
        var madeAt = row(id).get("made_at", OffsetDateTime.class).toInstant();

        list(CHECKER)
                .andExpect(result -> assertThat(Instant.parse(
                        JsonPath.<String>read(result.getResponse().getContentAsString(), "$.content[0].madeAt"))).isEqualTo(madeAt))
                .andExpect(jsonPath("$.content[0].kind").value("UJI_UBAH"))
                .andExpect(jsonPath("$.content[0].subjectType").value("UJI"))
                .andExpect(jsonPath("$.content[0].subjectId").value("1"))
                .andExpect(jsonPath("$.content[0].maker").value("ujia.hq1"))
                .andExpect(jsonPath("$.content[0].before.nama").value("Lama"))
                .andExpect(jsonPath("$.content[0].after.nama").value("Baru"))
                .andExpect(jsonPath("$.content[0].status").value("PENDING"))
                .andExpect(jsonPath("$.content[0].businessDate").value("2020-01-02"))
                .andExpect(jsonPath("$.content[0].lastDecisionDate").value("2020-01-09"));
    }

    @Test
    void theListIsNewestFirstPagedAndFilteredByStatus() throws Exception {
        var ids = new ArrayList<Integer>();
        for (int i = 1; i <= 3; i++) {
            ids.add((int) make(rename("" + i), MAKER));
        }
        act(CHECKER, ids.get(1), "reject").andExpect(status().isOk());

        list(CHECKER).andExpect(jsonPath("$.content[*].id").value(contains(ids.get(2), ids.get(1), ids.get(0))))
                .andExpect(jsonPath("$.size").value(20));
        list(CHECKER, "page", "1", "size", "2").andExpect(jsonPath("$.content[*].id").value(contains(ids.get(0))))
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.totalElements").value(3));
        list(CHECKER, "status", "PENDING").andExpect(jsonPath("$.content[*].id").value(contains(ids.get(2), ids.get(0))))
                .andExpect(jsonPath("$.totalElements").value(2));
        list(CHECKER, "status", "REJECTED").andExpect(jsonPath("$.content[*].id").value(contains(ids.get(1))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=0", "size=101", "status=LAIN", "page=abc", "list=LAIN"})
    void badListParametersAre400(String parameter) throws Exception {
        var parts = parameter.split("=");
        list(CHECKER, parts[0], parts[1]).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID"));
        list(CHECKER, "size", "100").andExpect(status().isOk());
    }

    // Issue #39, R19: one of the two lists

    @Test
    void theTwoListsSplitWhatTheCallerSees() throws Exception {
        int fromMaker = (int) make(rename("1"), MAKER);
        int fromChecker = (int) make(rename("2"), CHECKER);
        int aboutSubject = (int) make(rename("3"), SUBJECT);
        int fromTeller = (int) make(accounting("4"), TELLER);

        // Both are HQ: each checks what the other made, and never their own.
        list(MAKER, "list", "TO_CHECK").andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(contains(aboutSubject, fromChecker)))
                .andExpect(jsonPath("$.totalElements").value(2));
        list(MAKER, "list", "MADE_BY_ME").andExpect(jsonPath("$.content[*].id").value(contains(fromMaker)))
                .andExpect(jsonPath("$.totalElements").value(1));
        list(CHECKER, "list", "TO_CHECK").andExpect(jsonPath("$.content[*].id").value(contains(aboutSubject, fromMaker)));
        // Every one of these requests is about them.
        list(SUBJECT, "list", "TO_CHECK").andExpect(jsonPath("$.content").value(empty()));
        list(SUBJECT, "list", "MADE_BY_ME").andExpect(jsonPath("$.content[*].id").value(contains(aboutSubject)));
        // May check nothing.
        list(TELLER, "list", "TO_CHECK").andExpect(jsonPath("$.content").value(empty()));
        list(TELLER, "list", "MADE_BY_ME").andExpect(jsonPath("$.content[*].id").value(contains(fromTeller)));
        list(ACCOUNTANT, "list", "TO_CHECK").andExpect(jsonPath("$.content[*].id").value(contains(fromTeller)));
    }

    @Test
    void aListIsPagedAndFilteredWithoutTheOthersRequests() throws Exception {
        var mine = new ArrayList<Integer>();
        for (int i = 1; i <= 3; i++) {
            mine.add((int) make(rename("m" + i), MAKER));
            make(rename("c" + i), CHECKER);
        }
        act(CHECKER, mine.get(1), "reject").andExpect(status().isOk());

        list(CHECKER, "list", "TO_CHECK", "size", "2").andExpect(jsonPath("$.content[*].id").value(contains(mine.get(2), mine.get(1))))
                .andExpect(jsonPath("$.totalElements").value(3));
        list(CHECKER, "list", "TO_CHECK", "size", "2", "page", "1").andExpect(jsonPath("$.content[*].id").value(contains(mine.get(0))));
        list(CHECKER, "list", "TO_CHECK", "status", "PENDING").andExpect(jsonPath("$.content[*].id").value(contains(mine.get(2), mine.get(0))));
        list(MAKER, "list", "MADE_BY_ME", "status", "REJECTED").andExpect(jsonPath("$.content[*].id").value(contains(mine.get(1))));
    }

    @ParameterizedTest
    @EnumSource(ApprovalList.class)
    void neitherListReachesAnotherBranchOrTenant(ApprovalList list) throws Exception {
        make(inBranch001("1"), MAKER_001);
        make(rename("2"), MAKER);

        for (var outsider : List.of(staff("ujia", "ujia.teller1", "002", StaffRole.TELLER), ACCOUNTANT_002, HQ_B,
                staff("ujib", "ujia.hq1", "001", StaffRole.HQ))) {
            list(outsider, "list", list.name()).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
    }

    // R6: approving

    @Test
    void approvingAppliesTheChangeAndMarksTheRequestTogether() throws Exception {
        long id = make();

        act(CHECKER, id, "approve").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.decidedBy").value("ujia.hq2"))
                .andExpect(jsonPath("$.decidedAt").isNotEmpty());

        assertThat(branchName()).isEqualTo("Baru");
        assertThat(statusOf(id)).isEqualTo("APPROVED");
        assertThat(handler.received).isEqualTo(new ApprovalRequest(id, "UJI_UBAH", "UJI", "1", null, "ujia.hq1",
                Map.of("nama", "Lama"), Map.of("nama", "Baru")));
    }

    @Test
    void whenTheHandlerFailsNothingIsApplied() {
        long id = make();
        handler.afterApplying = () -> {
            throw new IllegalStateException("gagal");
        };

        assertThatThrownBy(() -> callAs(CHECKER, () -> decisions.approve(id, CHECKER))).hasMessage("gagal");

        assertThat(branchName()).isEqualTo("Lama");
        assertThat(statusOf(id)).isEqualTo("PENDING");
        assertThat(audited()).containsExactly("APPROVAL_REQUEST_MADE");
    }

    // R7: who may check

    @ParameterizedTest
    @ValueSource(strings = {"approve", "reject"})
    void theMakerTheSubjectAndAnyoneTheKindDoesNotAcceptGet403(String action) throws Exception {
        long id = make();

        for (var refused : List.of(MAKER, SUBJECT, TELLER, ACCOUNTANT)) {
            act(refused, id, action).andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.code").value("NOT_ALLOWED"));
        }

        assertThat(statusOf(id)).isEqualTo("PENDING");
        assertThat(handler.calls).isZero();
        act(CHECKER, id, action).andExpect(status().isOk());
    }

    @Test
    void theRefusalComesBeforeTheStatus() throws Exception {
        long id = make();
        act(CHECKER, id, "approve").andExpect(status().isOk());

        act(MAKER, id, "approve").andExpect(status().isForbidden());
        act(TELLER, id, "reject").andExpect(status().isForbidden());
        act(CHECKER, id, "withdraw").andExpect(status().isForbidden());
    }

    // R8: rejecting

    @Test
    void rejectingStoresTheReasonAndAppliesNothing() throws Exception {
        long id = make();

        act(CHECKER, id, "reject").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.reason").value("Data salah"))
                .andExpect(jsonPath("$.decidedBy").value("ujia.hq2"));

        assertThat(branchName()).isEqualTo("Lama");
        assertThat(handler.calls).isZero();
        assertThat(row(id).get("reason")).isEqualTo("Data salah");
    }

    @Test
    void aRejectionNeedsAReason() throws Exception {
        long id = make();

        for (var body : List.of("{}", "{\"reason\": null}", "{\"reason\": \"\"}", "{\"reason\": \"  \"}",
                "{\"reason\": \"a\\u0000b\"}", "{\"reason\": \"" + "x".repeat(501) + "\"}")) {
            mvc.perform(post("/api/approvals/{id}/reject", id).header("Authorization", bearer(CHECKER))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.reason").exists())
                    .andExpect(jsonPath("$.code").value("INVALID"));
        }
        mvc.perform(post("/api/approvals/{id}/reject", id).header("Authorization", bearer(CHECKER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID"));
        assertThat(statusOf(id)).isEqualTo("PENDING");

        mvc.perform(post("/api/approvals/{id}/reject", id).header("Authorization", bearer(CHECKER))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"" + "x".repeat(500) + "\"}"))
                .andExpect(status().isOk());
    }

    // R9: withdrawing

    @Test
    void onlyTheMakerMayWithdraw() throws Exception {
        long id = make();

        for (var refused : List.of(CHECKER, SUBJECT, TELLER)) {
            act(refused, id, "withdraw").andExpect(status().isForbidden());
        }
        assertThat(statusOf(id)).isEqualTo("PENDING");

        act(MAKER, id, "withdraw").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.decidedBy").value("ujia.hq1"));
        assertThat(branchName()).isEqualTo("Lama");
    }

    // R10: only a Pending request can be decided

    @ParameterizedTest
    @EnumSource(value = ApprovalStatus.class, names = "PENDING", mode = EnumSource.Mode.EXCLUDE)
    void aDecidedRequestCannotBeDecidedAgain(ApprovalStatus decided) throws Exception {
        long id = make();
        switch (decided) {
            case APPROVED -> act(CHECKER, id, "approve").andExpect(status().isOk());
            case REJECTED -> act(CHECKER, id, "reject").andExpect(status().isOk());
            case WITHDRAWN -> act(MAKER, id, "withdraw").andExpect(status().isOk());
            default -> {
                businessDate(LAST_DAY.plusDays(1));
                list(CHECKER);
            }
        }
        assertThat(statusOf(id)).isEqualTo(decided.name());
        int applied = handler.calls;

        for (var refused : List.of(act(CHECKER, id, "approve"), act(CHECKER, id, "reject"), act(MAKER, id, "withdraw"))) {
            refused.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_PENDING"))
                    .andExpect(jsonPath("$.requestStatus").value(decided.name()));
        }

        assertThat(statusOf(id)).isEqualTo(decided.name());
        assertThat(handler.calls).isEqualTo(applied);
    }

    @ParameterizedTest
    @ValueSource(strings = {"approve", "reject", "withdraw"})
    void ofTwoDecisionsAtOnceTheSecondIsRefused(String other) throws Exception {
        long id = make();
        var applying = new CountDownLatch(1);
        // The first approval holds the request until the other decision waits for it.
        handler.afterApplying = () -> {
            applying.countDown();
            awaitLockWait();
        };
        var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> approval = () -> act(CHECKER, id, "approve").andReturn().getResponse().getStatus();
            var first = executor.submit(approval);
            assertThat(applying.await(10, TimeUnit.SECONDS)).isTrue();
            var second = executor.submit(() -> act(other.equals("withdraw") ? MAKER : staff("ujia", "ujia.hq4", "001", StaffRole.HQ),
                    id, other).andReturn().getResponse().getStatus());

            assertThat(first.get(20, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(second.get(20, TimeUnit.SECONDS)).isEqualTo(409);
        } finally {
            executor.shutdownNow();
        }
        assertThat(handler.calls).isOne();
        assertThat(statusOf(id)).isEqualTo("APPROVED");
    }

    // R11: a change that can no longer be applied

    @Test
    void aConflictIs409AndTheRequestStaysPending() throws Exception {
        long id = make();
        handler.afterApplying = () -> {
            throw new ApprovalConflictException("UJI_BERUBAH", "Sudah berubah");
        };

        act(CHECKER, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("Sudah berubah"))
                .andExpect(jsonPath("$.code").value("UJI_BERUBAH"));

        assertThat(branchName()).isEqualTo("Lama");
        assertThat(statusOf(id)).isEqualTo("PENDING");
        act(CHECKER, id, "reject").andExpect(status().isOk());
    }

    // R12: another system fails

    @Test
    void whenAnotherSystemFailsTheErrorIsRecordedAndApprovingAgainApplies() throws Exception {
        long id = make();
        handler.afterApplying = () -> {
            throw new ApprovalUnavailableException("UJI_MATI", new IllegalStateException("rahasia sistem lain"));
        };

        act(CHECKER, id, "approve").andExpect(status().isBadGateway())
                .andExpect(content().string(containsString("UJI_MATI")))
                .andExpect(jsonPath("$.code").value("OTHER_SYSTEM_FAILED"))
                .andExpect(content().string(not(containsString("rahasia"))));

        assertThat(branchName()).isEqualTo("Lama");
        assertThat(statusOf(id)).isEqualTo("PENDING");
        assertThat(audited()).containsExactly("APPROVAL_REQUEST_MADE", "APPROVAL_REQUEST_APPROVAL_FAILED");
        assertThat(owner.fetchSingle("select approval_request_id, username, branch_code, after->>'error' from audit_record"
                + " where action = 'APPROVAL_REQUEST_APPROVAL_FAILED'").intoList()).containsExactly(id, "ujia.hq2", "001", "UJI_MATI");
        list(CHECKER).andExpect(jsonPath("$.content[0].lastError").value("UJI_MATI"))
                .andExpect(jsonPath("$.content[0].lastErrorAt").isNotEmpty());

        handler.afterApplying = () -> {};
        act(CHECKER, id, "approve").andExpect(status().isOk());
        assertThat(branchName()).isEqualTo("Baru");
    }

    @Test
    void aRequestDecidedWhileTheFailureIsBeingRecordedKeepsItsDecision() throws Exception {
        long id = make();
        handler.afterApplying = () -> {
            // Runs once the approval has rolled back and let go of the request, before the failure is recorded.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int completion) {
                    owner.execute("update approval_request set status = 'WITHDRAWN', decided_by = maker, decided_at = now()"
                            + " where id = ?", id);
                }
            });
            throw new ApprovalUnavailableException("UJI_MATI", new IllegalStateException());
        };

        act(CHECKER, id, "approve").andExpect(status().isBadGateway());

        assertThat(statusOf(id)).isEqualTo("WITHDRAWN");
        assertThat(row(id).get("last_error")).isNull();
        assertThat(audited()).as("the attempt is still audited")
                .containsExactly("APPROVAL_REQUEST_MADE", "APPROVAL_REQUEST_APPROVAL_FAILED");
    }

    // R13, R14, R15: expiry

    @Test
    void aRequestCanBeDecidedOnItsLastDay() throws Exception {
        long id = make();
        businessDate(LAST_DAY);

        act(CHECKER, id, "approve").andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"approve", "reject", "withdraw"})
    void actingOnAnOverdueRequestExpiresItAndIsRefused(String action) throws Exception {
        long id = make();
        businessDate(LAST_DAY.plusDays(1));

        act(action.equals("withdraw") ? MAKER : CHECKER, id, action).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("expired")))
                .andExpect(jsonPath("$.code").value("NOT_PENDING")).andExpect(jsonPath("$.requestStatus").value("EXPIRED"));

        assertThat(statusOf(id)).as("kept although the action was refused").isEqualTo("EXPIRED");
        assertThat(row(id).get("decided_by")).as("nobody decided it").isNull();
        assertThat(branchName()).isEqualTo("Lama");
        assertThat(audited()).containsExactly("APPROVAL_REQUEST_MADE", "APPROVAL_REQUEST_EXPIRED");
        assertThat(expiryRecord()).containsExactly(action.equals("withdraw") ? "ujia.hq1" : "ujia.hq2", id, true);
    }

    @Test
    void someoneWhoMayNotDecideAnOverdueRequestDoesNotExpireIt() throws Exception {
        long id = make();
        businessDate(LAST_DAY.plusDays(1));

        act(TELLER, id, "approve").andExpect(status().isForbidden());
        list(TELLER).andExpect(jsonPath("$.content").value(empty()));

        assertThat(statusOf(id)).isEqualTo("PENDING");
    }

    @Test
    void listingExpiresOverdueRequests() throws Exception {
        long overdue = make();
        businessDate(LAST_DAY);
        long current = make(rename("2"), MAKER);
        list(CHECKER, "status", "PENDING").andExpect(jsonPath("$.totalElements").value(2));
        businessDate(LAST_DAY.plusDays(1));

        list(CHECKER, "status", "PENDING").andExpect(jsonPath("$.content[*].id").value(contains((int) current)));
        list(CHECKER, "status", "EXPIRED").andExpect(jsonPath("$.content[*].id").value(contains((int) overdue)));
        assertThat(statusOf(overdue)).isEqualTo("EXPIRED");
    }

    @Autowired
    ApprovalSweep sweep;

    @Autowired
    TenantScope tenantScope;

    void sweep() {
        tenantScope.runAsSystem("ujia", SystemActor.EOD, () -> tx.executeWithoutResult(s -> sweep.expireOverdue(SystemActor.EOD)));
    }

    /** Issue #21, R9: EOD expires what is overdue, and the last day to decide is not. */
    @Test
    void eodExpiresARequestOnlyAfterItsLastDay() {
        long id = make();
        long otherTenants = make(rename("1"), HQ_B);
        businessDate(LAST_DAY);
        sweep();
        assertThat(statusOf(id)).isEqualTo("PENDING");

        owner.execute("update business_date set business_date = ? where tenant_id in ('ujia', 'ujib')", LAST_DAY.plusDays(1));
        sweep();

        assertThat(statusOf(id)).isEqualTo("EXPIRED");
        assertThat(row(id).get("decided_by")).isNull();
        assertThat(expiryRecord()).containsExactly("EOD", id, true);
        assertThat(statusOf(otherTenants)).isEqualTo("PENDING");
    }

    @Test
    void eodLeavesARequestSomeoneIsDeciding() throws Exception {
        long deciding = make();
        long other = make(rename("2"), MAKER);
        businessDate(LAST_DAY.plusDays(1));
        var executor = Executors.newSingleThreadExecutor();
        try {
            owner.transaction(held -> {
                held.dsl().execute("select 1 from approval_request where id = ? for update", deciding);
                executor.submit(this::sweep).get(10, TimeUnit.SECONDS);
            });
        } finally {
            executor.shutdownNow();
        }
        assertThat(statusOf(deciding)).isEqualTo("PENDING");
        assertThat(statusOf(other)).isEqualTo("EXPIRED");
    }

    @Test
    void listingDoesNotWaitForARequestSomeoneElseIsDeciding() throws Exception {
        long id = make();
        businessDate(LAST_DAY.plusDays(1));
        var executor = Executors.newSingleThreadExecutor();
        try {
            owner.transaction(held -> {
                held.dsl().execute("select 1 from approval_request where id = ? for update", id);
                executor.submit(() -> list(CHECKER).andExpect(status().isOk())).get(10, TimeUnit.SECONDS);
            });
        } finally {
            executor.shutdownNow();
        }
        assertThat(statusOf(id)).isEqualTo("PENDING");
    }

    @Test
    void aTenantsOwnSettingAppliesToRequestsMadeAfterIt() {
        long before = make();
        owner.execute("insert into approval_setting (tenant_id, expiry_business_days) values ('ujia', 1), ('ujib', 20)");
        long after = make(rename("2"), MAKER);

        assertThat(row(before).get("last_decision_date", LocalDate.class)).isEqualTo(LAST_DAY);
        assertThat(row(after).get("last_decision_date", LocalDate.class)).isEqualTo(LocalDate.of(2020, 1, 3));
    }

    // R16: audit

    @Test
    void everyStepIsAuditedWithTheRequestsId() throws Exception {
        long approved = make(rename("1"), MAKER);
        act(CHECKER, approved, "approve");
        long rejected = make(rename("1"), MAKER);
        act(CHECKER, rejected, "reject");
        long withdrawn = make(rename("1"), MAKER);
        act(MAKER, withdrawn, "withdraw");

        var records = owner.fetch("select action, approval_request_id, subject_type, subject_id, username, branch_code,"
                + " tenant_id, business_date from audit_record order by id");
        assertThat(records).extracting(r -> r.get("action") + " " + r.get("approval_request_id") + " " + r.get("username")
                        + " " + r.get("branch_code"))
                .containsExactly(
                        "APPROVAL_REQUEST_MADE " + approved + " ujia.hq1 002",
                        "APPROVAL_REQUEST_APPROVED " + approved + " ujia.hq2 001",
                        "APPROVAL_REQUEST_MADE " + rejected + " ujia.hq1 002",
                        "APPROVAL_REQUEST_REJECTED " + rejected + " ujia.hq2 001",
                        "APPROVAL_REQUEST_MADE " + withdrawn + " ujia.hq1 002",
                        "APPROVAL_REQUEST_WITHDRAWN " + withdrawn + " ujia.hq1 002");
        assertThat(records).allSatisfy(r -> {
            assertThat(r.get("tenant_id")).isEqualTo("ujia");
            assertThat(r.get("business_date", LocalDate.class)).isEqualTo(MADE_ON);
            assertThat(r.get("subject_type")).isEqualTo("APPROVAL_REQUEST");
            assertThat(r.get("subject_id")).isEqualTo(String.valueOf(r.get("approval_request_id")));
        });
        assertThat(owner.fetchSingle("select after->'before'->>'nama', after->'after'->>'nama', after->>'kind' from audit_record"
                        + " where action = 'APPROVAL_REQUEST_MADE' and approval_request_id = ?", approved).intoList())
                .containsExactly("Lama", "Baru", "UJI_UBAH");
        assertThat(owner.fetchValue("select after->>'reason' from audit_record where action = 'APPROVAL_REQUEST_REJECTED'"))
                .isEqualTo("Data salah");
    }

    @Test
    void anExpiryIsAuditedAsAutomaticUnderWhoeverBroughtItToLight() throws Exception {
        long id = make();
        businessDate(LAST_DAY.plusDays(1));
        list(CHECKER);

        assertThat(expiryRecord()).containsExactly("ujia.hq2", id, true);
        assertThat(audited()).containsExactly("APPROVAL_REQUEST_MADE", "APPROVAL_REQUEST_EXPIRED", "APPROVAL_REQUEST_LISTED");
    }

    @Test
    void aListingIsAuditedWithItsFilter() throws Exception {
        list(CHECKER, "status", "PENDING").andExpect(status().isOk());

        assertThat(owner.fetchSingle("select action, username, subject_id, after->>'status', (after->>'size')::int from audit_record")
                .intoList()).containsExactly("APPROVAL_REQUEST_LISTED", "ujia.hq2", null, "PENDING", 20);
    }

    @Test
    void aListingIsAuditedWithTheListAskedFor() throws Exception {
        list(CHECKER, "list", "TO_CHECK").andExpect(status().isOk());
        list(CHECKER).andExpect(status().isOk());

        assertThat(owner.fetch("select after->>'list' from audit_record order by id").getValues(0, String.class))
                .containsExactly("TO_CHECK", null);
    }

    @Test
    void aListingIsAuditedWithTheRequestsItShowed() throws Exception {
        long first = make(rename("1"), MAKER);
        long second = make(rename("2"), MAKER);
        list(CHECKER, "size", "1").andExpect(status().isOk());
        list(CHECKER).andExpect(status().isOk());

        assertThat(owner.fetch("select after->>'ids' from audit_record where action = 'APPROVAL_REQUEST_LISTED' order by id")
                .getValues(0, String.class)).containsExactly("[" + second + "]", "[" + second + ", " + first + "]");
    }

    // Issue #35, R17: requests limited to a branch

    /** Checked by ACCOUNTING, and limited to branch 001. */
    static NewApprovalRequest inBranch001(String subjectId) {
        return new NewApprovalRequest("UJI_AKUNTANSI", "UJI", subjectId, null, "001", null, Map.of("nilai", "x"));
    }

    static final StaffUser MAKER_001 = staff("ujia", "ujia.teller1", "001", StaffRole.TELLER);
    static final StaffUser ACCOUNTANT_002 = staff("ujia", "ujia.akun2", "002", StaffRole.ACCOUNTING);

    @ParameterizedTest
    @ValueSource(strings = {"approve", "reject", "withdraw"})
    void aRequestLimitedToABranchDoesNotExistForOtherBranches(String action) throws Exception {
        long id = make(inBranch001("1"), MAKER_001);
        // Its own maker, once moved, and someone who may check the kind, but in another branch.
        for (var outsider : List.of(staff("ujia", "ujia.teller1", "002", StaffRole.TELLER), ACCOUNTANT_002)) {
            list(outsider).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
            act(outsider, id, action).andExpect(status().isNotFound());
        }

        assertThat(statusOf(id)).isEqualTo("PENDING");
    }

    @Test
    void aRequestLimitedToABranchWorksAsUsualInsideIt() throws Exception {
        long approved = make(inBranch001("1"), MAKER_001);
        long withdrawn = make(inBranch001("2"), MAKER_001);

        list(MAKER_001).andExpect(jsonPath("$.totalElements").value(2));
        list(ACCOUNTANT).andExpect(jsonPath("$.totalElements").value(2));
        act(ACCOUNTANT, approved, "approve").andExpect(status().isOk());
        act(MAKER_001, withdrawn, "withdraw").andExpect(status().isOk());
    }

    @Test
    void hqOfAnotherBranchMayCheckARequestLimitedToABranch() throws Exception {
        long id = make(new NewApprovalRequest("UJI_UBAH", "UJI", "1", null, "001", null, Map.of("nama", "Baru")), MAKER_001);

        list(MAKER).andExpect(jsonPath("$.totalElements").value(1));
        act(MAKER, id, "approve").andExpect(status().isOk());

        assertThat(handler.received.branchCode()).isEqualTo("001");
    }

    @Test
    void listingFromAnotherBranchDoesNotExpireARequestItCannotSee() throws Exception {
        long id = make(inBranch001("1"), MAKER_001);
        businessDate(LAST_DAY.plusDays(1));

        list(ACCOUNTANT_002).andExpect(status().isOk());
        assertThat(statusOf(id)).isEqualTo("PENDING");

        list(ACCOUNTANT).andExpect(status().isOk());
        assertThat(statusOf(id)).isEqualTo("EXPIRED");
    }

    @Test
    void aHiddenRequestStillBlocksASecondOneForItsSubject() {
        make(inBranch001("1"), MAKER_001);

        assertThatThrownBy(() -> make(inBranch001("1"), ACCOUNTANT_002)).isInstanceOf(PendingApprovalExistsException.class);
    }

    // R19: isolation

    @ParameterizedTest
    @ValueSource(strings = {"approve", "reject", "withdraw"})
    void anotherTenantsRequestIsNotFound(String action) throws Exception {
        long id = make();
        // The same username in the other tenant changes nothing.
        for (var outsider : List.of(HQ_B, staff("ujib", "ujia.hq1", "001", StaffRole.HQ))) {
            act(outsider, id, action).andExpect(status().isNotFound());
            list(outsider).andExpect(jsonPath("$.totalElements").value(0));
        }
        act(CHECKER, 999_999_999, action).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));

        assertThat(statusOf(id)).isEqualTo("PENDING");
    }

    @Test
    void bothTenantsCanHaveAPendingRequestForTheSameSubject() {
        make(rename("1"), MAKER);
        long b = make(rename("1"), HQ_B);

        assertThat(row(b).get("tenant_id")).isEqualTo("ujib");
    }

    @Test
    void withoutATenantOrForAnotherTenantsStaffEverythingFails() {
        long id = make();
        List<Runnable> operations = List.of(
                () -> tx.execute(s -> approvals.request(rename("2"), MAKER)),
                () -> decisions.list(Optional.empty(), Optional.empty(), 0, 20, MAKER),
                () -> decisions.approve(id, CHECKER),
                () -> decisions.reject(id, "x", CHECKER),
                () -> decisions.withdraw(id, MAKER));

        for (var operation : operations) {
            assertThatThrownBy(operation::run).as("no tenant").isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> callAs(HQ_B, () -> {
                operation.run();
                return null;
            })).as("another tenant's transaction").isInstanceOf(IllegalStateException.class);
        }
        assertThat(statusOf(id)).isEqualTo("PENDING");
    }

    @Test
    void platformOperatorsAndAnonymousCallersAreRefused() throws Exception {
        long id = make();
        var operator = TOKENS.platformOperatorBearer("platform.op1");

        mvc.perform(get("/api/approvals")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/approvals").header("Authorization", operator)).andExpect(status().isForbidden());
        for (var action : List.of("approve", "reject", "withdraw")) {
            var path = "/api/approvals/" + id + "/" + action;
            var reason = "{\"reason\": \"Data salah\"}";
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(reason)).andExpect(status().isUnauthorized());
            mvc.perform(post(path).header("Authorization", operator).contentType(MediaType.APPLICATION_JSON).content(reason))
                    .andExpect(status().isForbidden());
        }
        assertThat(statusOf(id)).isEqualTo("PENDING");
    }

    // The contract of Approvals and of handlers

    @Test
    void makingARequestNeedsTheCallersTransactionAndAHandler() {
        assertThatThrownBy(() -> callAs(MAKER, () -> approvals.request(rename("1"), MAKER)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> make(new NewApprovalRequest("TAK_ADA", "UJI", "1", null, null, Map.of()), MAKER))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("TAK_ADA");
    }

    @Test
    void twoHandlersForOneKindAreRefused() {
        assertThatThrownBy(() -> new ApprovalHandlers(List.of(new RenameHandler(null), new RenameHandler(null))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("UJI_UBAH");
    }
}
