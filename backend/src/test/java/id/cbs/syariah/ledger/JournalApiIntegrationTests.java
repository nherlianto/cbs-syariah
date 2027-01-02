package id.cbs.syariah.ledger;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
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

import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.shared.Money;
import id.cbs.syariah.staff.StaffTokens;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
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
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Issue #19, AC9 and AC11: journal inquiry through the real security filter chain. Branch staff see
 * only their own branch's lines; HQ and ACCOUNTING see the whole tenant; every inquiry is audited.
 * Journals are posted through the ledger with the synthetic templates (synthetic, not for production).
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(JournalApiIntegrationTests.Tokens.class)
class JournalApiIntegrationTests {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    static final String TENANT_A = "ujja";
    static final String TENANT_B = "ujjb";
    static final LocalDate DAY_1 = LocalDate.of(2020, 1, 2);
    static final LocalDate DAY_2 = LocalDate.of(2020, 1, 3);
    static final StaffTokens TOKENS = new StaffTokens();
    static final String HQ = TOKENS.bearer(TENANT_A, "ujja.hq", "001", "hq");
    static final String ACCOUNTING = TOKENS.bearer(TENANT_A, "ujja.akuntansi", "003", "accounting");
    static final String TELLER_001 = TOKENS.bearer(TENANT_A, "ujja.teller1", "001", "teller");
    static final String TELLER_002 = TOKENS.bearer(TENANT_A, "ujja.teller2", "002", "teller");
    static final String SUPERVISOR_003 = TOKENS.bearer(TENANT_A, "ujja.spv3", "003", "supervisor");
    static final String HQ_B = TOKENS.bearer(TENANT_B, "ujjb.hq", "001", "hq");
    static final StaffUser POSTER_A = staff(TENANT_A, "ujja.teller2", "002", StaffRole.TELLER);
    static final StaffUser POSTER_B = staff(TENANT_B, "ujjb.teller", "001", StaffRole.TELLER);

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
    Ledger ledger;

    @Autowired
    JournalInquiry inquiry;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        cleanUp();
        LedgerTestData.tenant(TENANT_A, DAY_1);
        LedgerTestData.tenant(TENANT_B, LocalDate.of(2021, 6, 30));
    }

    @AfterEach
    void cleanUp() {
        LedgerTestData.reset(TENANT_A, TENANT_B);
        owner.execute("truncate audit_record");
    }

    long postJournal(StaffUser staff, String key, String reference, String cashBranch, String accountBranch, long rupiah) {
        return callAs(staff, () -> tx.execute(s -> ledger.post(new Posting(TransactionType.TABUNGAN_CASH_DEPOSIT,
                "TABUNGAN_WADIAH", key, reference, List.of(
                        new PostingAmount("CASH", cashBranch, Money.of(rupiah)),
                        new PostingAmount("CUSTOMER_ACCOUNT", accountBranch, Money.of(rupiah)))))).number());
    }

    /**
     * Journal 1 on day 1 lies in branch 001 only; journal 2 on day 1 is cash at 002 for a customer of
     * 001, so it has lines (and RAK) in both; journal 3 on day 2 lies in 002 only.
     */
    void postThreeJournals() {
        postJournal(POSTER_A, "k1", "TAB/001", "001", "001", 100);
        postJournal(POSTER_A, "k2", "TAB/002", "002", "001", 200);
        owner.execute("update business_date set business_date = ? where tenant_id = ?", DAY_2, TENANT_A);
        postJournal(POSTER_A, "k3", "TAB/003", "002", "002", 300);
    }

    ResultActions list(String token, String... params) throws Exception {
        var request = get("/api/journals").header("Authorization", token);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request);
    }

    Result<Record> auditRecords() {
        return owner.fetch("select * from audit_record where tenant_id = ? order by id", TENANT_A);
    }

    // Listing

    @Test
    void hqListsEveryJournalOfTheTenantNewestFirstWithAllLines() throws Exception {
        postThreeJournals();

        list(HQ)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].number").value(contains(3, 2, 1)))
                .andExpect(jsonPath("$.content[1].lines[*].branchCode").value(contains("002", "001", "001", "002")))
                .andExpect(jsonPath("$.content[1].lines[*].role").value(contains("CASH", "CUSTOMER_ACCOUNT", "RAK", "RAK")))
                .andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void accountingSeesTheWholeTenantFromAnyBranch() throws Exception {
        postThreeJournals();

        list(ACCOUNTING)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].number").value(contains(3, 2, 1)))
                .andExpect(jsonPath("$.content[1].lines.length()").value(4));
    }

    @Test
    void branchStaffSeeOnlyTheirOwnBranchsLinesAndJournals() throws Exception {
        postThreeJournals();

        list(TELLER_002)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].number").value(contains(3, 2)))
                .andExpect(jsonPath("$.content[*].lines[*].branchCode").value(contains("002", "002", "002", "002")))
                .andExpect(jsonPath("$.content[1].lines[*].role").value(contains("CASH", "RAK")))
                .andExpect(jsonPath("$.totalElements").value(2));
        list(TELLER_001)
                .andExpect(jsonPath("$.content[*].number").value(contains(2, 1)))
                .andExpect(jsonPath("$.content[0].lines[*].role").value(contains("CUSTOMER_ACCOUNT", "RAK")));
        list(SUPERVISOR_003)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(empty()))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void aJournalShowsWhatWasPostedWithExactAmounts() throws Exception {
        postJournal(POSTER_A, "k1", "TAB/001", "002", "002", 1_500_000);

        list(HQ)
                .andExpect(jsonPath("$.content[0].number").value(1))
                .andExpect(jsonPath("$.content[0].idempotencyKey").doesNotExist())
                .andExpect(jsonPath("$.content[0].businessDate").value("2020-01-02"))
                .andExpect(jsonPath("$.content[0].postedAt").isString())
                .andExpect(jsonPath("$.content[0].transactionType").value("TABUNGAN_CASH_DEPOSIT"))
                .andExpect(jsonPath("$.content[0].product").value("TABUNGAN_WADIAH"))
                .andExpect(jsonPath("$.content[0].templateVersion").value(1))
                .andExpect(jsonPath("$.content[0].reference").value("TAB/001"))
                .andExpect(jsonPath("$.content[0].postedBy").value("ujja.teller2"))
                .andExpect(jsonPath("$.content[0].postedByKind").value("STAFF"))
                .andExpect(jsonPath("$.content[0].lines[0].lineNumber").value(1))
                .andExpect(jsonPath("$.content[0].lines[0].role").value("CASH"))
                .andExpect(jsonPath("$.content[0].lines[0].glAccountCode").value("101.02"))
                .andExpect(jsonPath("$.content[0].lines[0].glAccountName").value("Kas Teller"))
                .andExpect(jsonPath("$.content[0].lines[0].branchCode").value("002"))
                .andExpect(jsonPath("$.content[0].lines[0].side").value("DEBIT"))
                .andExpect(jsonPath("$.content[0].lines[0].amount").value("1500000.00"))
                .andExpect(jsonPath("$.content[0].lines[1].side").value("CREDIT"));
    }

    @Test
    void filtersByBusinessDateRangeInclusive() throws Exception {
        postThreeJournals();

        list(HQ, "from", "2020-01-02", "to", "2020-01-02").andExpect(jsonPath("$.content[*].number").value(contains(2, 1)));
        list(HQ, "from", "2020-01-03").andExpect(jsonPath("$.content[*].number").value(contains(3)));
        list(HQ, "to", "2020-01-02").andExpect(jsonPath("$.content[*].number").value(contains(2, 1)));
        list(HQ, "from", "2020-01-04").andExpect(jsonPath("$.content").value(empty()));
    }

    @Test
    void filtersByReference() throws Exception {
        postThreeJournals();

        list(HQ, "reference", "TAB/002").andExpect(jsonPath("$.content[*].number").value(contains(2)));
        list(HQ, "reference", "TAB/00").andExpect(jsonPath("$.content").value(empty()));
    }

    @Test
    void filtersByGlAccountAndStillShowsTheJournalsOtherVisibleLines() throws Exception {
        postThreeJournals();

        list(HQ, "glAccount", "190.01")
                .andExpect(jsonPath("$.content[*].number").value(contains(2)))
                .andExpect(jsonPath("$.content[0].lines.length()").value(4));
        list(HQ, "glAccount", "210.01").andExpect(jsonPath("$.content[*].number").value(contains(3, 2, 1)));
        // In branch 002's books only journal 3 touches the wadiah control account; journal 2's line is in 001.
        list(TELLER_002, "glAccount", "210.01").andExpect(jsonPath("$.content[*].number").value(contains(3)));
    }

    @Test
    void filtersCombine() throws Exception {
        postThreeJournals();

        list(HQ, "from", "2020-01-02", "to", "2020-01-02", "glAccount", "190.01", "reference", "TAB/002")
                .andExpect(jsonPath("$.content[*].number").value(contains(2)));
        list(HQ, "from", "2020-01-03", "reference", "TAB/002").andExpect(jsonPath("$.content").value(empty()));
    }

    @Test
    void listsInPages() throws Exception {
        postThreeJournals();

        list(HQ, "page", "0", "size", "2")
                .andExpect(jsonPath("$.content[*].number").value(contains(3, 2)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3));
        list(HQ, "page", "1", "size", "2").andExpect(jsonPath("$.content[*].number").value(contains(1)));
        list(HQ, "page", String.valueOf(Integer.MAX_VALUE), "size", "100")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(empty()));
        list(HQ).andExpect(jsonPath("$.size").value(20));
    }

    @Test
    void blankFiltersAreNoFilter() throws Exception {
        postThreeJournals();

        list(HQ, "reference", " ", "glAccount", "").andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void invalidFiltersOrPagingAre400ProblemDetails() throws Exception {
        for (var params : List.of(
                List.of("from", "2020-01-03", "to", "2020-01-02"),
                List.of("from", "kemarin"),
                List.of("from", "+9999999-01-01"),
                List.of("to", "-9999-01-01"),
                List.of("reference", "r".repeat(101)),
                List.of("glAccount", "1".repeat(21)),
                // Postgres text cannot hold a NUL, so it must not reach the query.
                List.of("reference", "TAB\0"),
                List.of("glAccount", "101\0"),
                List.of("size", "0"),
                List.of("size", "101"),
                List.of("page", "-1"),
                List.of("size", "abc"))) {
            list(HQ, params.toArray(String[]::new))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string("Content-Type", containsString("application/problem+json")))
                    .andExpect(jsonPath("$.status").value(400));
        }
        list(HQ, "from", "2020-01-03", "to", "2020-01-02").andExpect(jsonPath("$.errors.to").exists());
        list(HQ, "reference", "r".repeat(101)).andExpect(jsonPath("$.errors.reference").exists());
        list(HQ, "glAccount", "1".repeat(21)).andExpect(jsonPath("$.errors.glAccount").exists());
        assertThat(auditRecords()).as("a rejected request reads nothing").isEmpty();
    }

    @Test
    void filterBoundariesAreAccepted() throws Exception {
        list(HQ, "reference", "r".repeat(100), "glAccount", "1".repeat(20), "size", "100", "page", "0")
                .andExpect(status().isOk());
        list(HQ, "size", "1").andExpect(status().isOk());
        list(HQ, "from", "0001-01-01", "to", "9999-12-31").andExpect(status().isOk());
        list(HQ, "from", "0000-12-31").andExpect(jsonPath("$.errors.from").exists());
        list(HQ, "to", "+10000-01-01").andExpect(jsonPath("$.errors.to").exists());
    }

    // One journal

    @Test
    void hqViewsAJournalByNumberWithAllLines() throws Exception {
        postThreeJournals();

        mvc.perform(get("/api/journals/{number}", 2).header("Authorization", HQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.number").value(2))
                .andExpect(jsonPath("$.idempotencyKey").doesNotExist())
                .andExpect(jsonPath("$.reference").value("TAB/002"))
                .andExpect(jsonPath("$.lines[*].branchCode").value(contains("002", "001", "001", "002")))
                .andExpect(jsonPath("$.lines[*].amount").value(contains("200.00", "200.00", "200.00", "200.00")));
    }

    @Test
    void branchStaffViewOnlyTheirBranchsLinesOfAJournal() throws Exception {
        postThreeJournals();

        mvc.perform(get("/api/journals/{number}", 2).header("Authorization", TELLER_001))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[*].role").value(contains("CUSTOMER_ACCOUNT", "RAK")))
                .andExpect(jsonPath("$.lines[*].branchCode").value(contains("001", "001")));
        mvc.perform(get("/api/journals/{number}", 3).header("Authorization", TELLER_001))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Content-Type", containsString("application/problem+json")));
    }

    /** Otherwise the answer would tell branch staff which journals other branches have. */
    @Test
    void aJournalOfAnotherBranchGivesTheSameAnswerAsOneThatDoesNotExist() throws Exception {
        postThreeJournals();
        var answers = new ArrayList<String>();
        for (int number : List.of(3, 99)) { // 3 lies in branch 002 only; 99 does not exist
            var response = mvc.perform(get("/api/journals/{number}", number).header("Authorization", TELLER_001))
                    .andReturn().getResponse();
            answers.add(response.getStatus() + " " + response.getContentType() + " "
                    + response.getContentAsString().replaceAll("\\b" + number + "\\b", "N"));
        }

        assertThat(answers.get(0)).startsWith("404 ").contains("N").isEqualTo(answers.get(1));
    }

    @Test
    void anUnknownJournalIs404() throws Exception {
        postThreeJournals();

        mvc.perform(get("/api/journals/{number}", 99).header("Authorization", HQ)).andExpect(status().isNotFound());
        mvc.perform(get("/api/journals/{number}", "abc").header("Authorization", HQ)).andExpect(status().isBadRequest());
    }

    // Audit

    @Test
    void everyInquiryIsAuditedAsAView() throws Exception {
        postThreeJournals();
        Instant before = Instant.now().truncatedTo(ChronoUnit.MICROS);

        list(TELLER_002, "from", "2020-01-02", "reference", "TAB/002", "glAccount", "190.01", "page", "0", "size", "5")
                .andExpect(status().isOk());
        mvc.perform(get("/api/journals/{number}", 2).header("Authorization", HQ)).andExpect(status().isOk());
        Instant after = Instant.now();

        var records = auditRecords();
        assertThat(records.getValues("tenant_id", String.class)).containsOnly(TENANT_A);
        assertThat(records.getValues("occurred_at", OffsetDateTime.class))
                .allSatisfy(at -> assertThat(at.toInstant()).isBetween(before, after));
        assertThat(records.getValues("action", String.class)).containsExactly("JOURNAL_LISTED", "JOURNAL_VIEWED");
        assertThat(records.getValues("subject_type", String.class)).containsOnly("JOURNAL");
        assertThat(records.getValues("subject_id", String.class)).containsExactly(null, "2");
        assertThat(records.getValues("username", String.class)).containsExactly("ujja.teller2", "ujja.hq");
        assertThat(records.getValues("branch_code", String.class)).containsExactly("002", "001");
        assertThat(records.getValues("business_date", LocalDate.class)).containsOnly(DAY_2);
        var criteria = owner.fetchSingle("select after->>'from', after->>'to', after->>'reference', after->>'glAccount',"
                + " (after->>'page')::int, (after->>'size')::int from audit_record where action = 'JOURNAL_LISTED'");
        assertThat(criteria.intoList()).containsExactly("2020-01-02", null, "TAB/002", "190.01", 0, 5);
    }

    @Test
    void aViewOfAJournalTheStaffMemberCannotSeeIsAuditedToo() throws Exception {
        postThreeJournals();

        // Journal 3 lies in branch 002 only; journal 99 does not exist. Both look the same to the caller.
        mvc.perform(get("/api/journals/{number}", 3).header("Authorization", TELLER_001)).andExpect(status().isNotFound());
        mvc.perform(get("/api/journals/{number}", 99).header("Authorization", HQ)).andExpect(status().isNotFound());

        var records = auditRecords();
        assertThat(records).extracting(r -> r.get("action"), r -> r.get("subject_id"), r -> r.get("username"))
                .containsExactly(tuple("JOURNAL_VIEW_NOT_FOUND", "3", "ujja.teller1"), tuple("JOURNAL_VIEW_NOT_FOUND", "99", "ujja.hq"));
    }

    @Test
    void tenantBsInquiriesAreAuditedUnderTenantB() throws Exception {
        postThreeJournals();

        list(HQ_B).andExpect(status().isOk());
        mvc.perform(get("/api/journals/{number}", 1).header("Authorization", HQ_B)).andExpect(status().isNotFound());

        assertThat(auditRecords()).isEmpty();
        assertThat(owner.fetch("select action, subject_id from audit_record where tenant_id = ? order by id", TENANT_B))
                .extracting(r -> r.get(0), r -> r.get(1))
                .containsExactly(tuple("JOURNAL_LISTED", null), tuple("JOURNAL_VIEW_NOT_FOUND", "1"));
    }

    // Reversals (issue #20, R14)

    @Autowired
    Reversals reversals;

    @Test
    void aJournalAndItsReversalShowEachOther() throws Exception {
        postThreeJournals();
        var hq = staff(TENANT_A, "ujja.hq", "001", StaffRole.HQ);
        callAs(hq, () -> tx.execute(s -> reversals.reverse(2, "ujja.hq")));

        list(HQ)
                .andExpect(jsonPath("$.content[*].number").value(contains(4, 3, 2, 1)))
                .andExpect(jsonPath("$.content[*].reverses").value(contains(2, null, null, null)))
                .andExpect(jsonPath("$.content[*].reversedBy").value(contains(null, null, 4, null)));
        list(HQ, "reference", "TAB/002").andExpect(jsonPath("$.content[*].number").value(contains(4, 2)));
        mvc.perform(get("/api/journals/{number}", 2).header("Authorization", HQ))
                .andExpect(jsonPath("$.reversedBy").value(4)).andExpect(jsonPath("$.reverses").isEmpty());

        // Branch 002 sees both journals, with its own lines only; branch 003 sees neither.
        mvc.perform(get("/api/journals/{number}", 4).header("Authorization", TELLER_002))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reverses").value(2)).andExpect(jsonPath("$.reversedBy").isEmpty())
                .andExpect(jsonPath("$.lines[*].branchCode").value(contains("002", "002")))
                .andExpect(jsonPath("$.lines[*].side").value(contains("CREDIT", "DEBIT")));
        mvc.perform(get("/api/journals/{number}", 2).header("Authorization", TELLER_002))
                .andExpect(jsonPath("$.reversedBy").value(4)).andExpect(jsonPath("$.lines.length()").value(2));
        mvc.perform(get("/api/journals/{number}", 4).header("Authorization", SUPERVISOR_003)).andExpect(status().isNotFound());
    }

    // Read only

    @Test
    void thereIsNoPostingEndpoint() throws Exception {
        postThreeJournals();
        var json = MediaType.APPLICATION_JSON;

        mvc.perform(post("/api/journals").header("Authorization", HQ).contentType(json).content("{}"))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(put("/api/journals/{number}", 1).header("Authorization", HQ).contentType(json).content("{}"))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(patch("/api/journals/{number}", 1).header("Authorization", HQ).contentType(json).content("{}"))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/journals/{number}", 1).header("Authorization", HQ)).andExpect(status().isMethodNotAllowed());

        assertThat(owner.fetchCount(org.jooq.impl.DSL.table("journal"))).isEqualTo(3);
    }

    @Test
    void aPlatformOperatorOrAnonymousCallerCannotReadJournals() throws Exception {
        postThreeJournals();

        list(TOKENS.platformOperatorBearer("platform.op1")).andExpect(status().isForbidden());
        mvc.perform(get("/api/journals")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/journals/{number}", 1)).andExpect(status().isUnauthorized());
    }

    /** Checked before the filters, so a missing tenant is never reported as a bad filter or an empty list. */
    @Test
    void inquiryWithoutATenantFails() {
        var nowhere = new JournalQuery(DAY_2, DAY_1, null, null);

        assertThatThrownBy(() -> inquiry.list(nowhere, 0, 20, POSTER_A))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");
        assertThatThrownBy(() -> inquiry.find(1, POSTER_A))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");
    }

    // AC11: tenant B

    @Test
    void tenantBCannotReadTenantAsJournals() throws Exception {
        postThreeJournals();
        postJournal(POSTER_B, "kb", "MILIK-B", "001", "001", 999);

        list(HQ_B).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].reference").value(contains("MILIK-B")))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/journals/{number}", 2).header("Authorization", HQ_B)).andExpect(status().isNotFound());
        list(HQ_B, "reference", "TAB/001").andExpect(jsonPath("$.content").value(empty()));
        list(HQ_B, "from", "2020-01-02", "to", "2020-01-03").andExpect(jsonPath("$.content").value(empty()));
    }

    @Test
    void tenantBsJournalNumberOneIsItsOwn() throws Exception {
        postThreeJournals();
        postJournal(POSTER_B, "k1", "MILIK-B", "001", "001", 999);

        mvc.perform(get("/api/journals/{number}", 1).header("Authorization", HQ_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reference").value("MILIK-B"))
                .andExpect(jsonPath("$.lines[0].amount").value("999.00"));
        mvc.perform(get("/api/journals/{number}", 1).header("Authorization", HQ))
                .andExpect(jsonPath("$.reference").value("TAB/001"));
    }
}
