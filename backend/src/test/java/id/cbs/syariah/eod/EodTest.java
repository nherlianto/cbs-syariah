package id.cbs.syariah.eod;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.ledger.BranchTotal;
import id.cbs.syariah.ledger.Ledger;
import id.cbs.syariah.ledger.LedgerTestData;
import id.cbs.syariah.ledger.Posting;
import id.cbs.syariah.ledger.PostingAmount;
import id.cbs.syariah.ledger.ReversedJournal;
import id.cbs.syariah.ledger.Side;
import id.cbs.syariah.ledger.SubledgerReversal;
import id.cbs.syariah.ledger.SubledgerTotals;
import id.cbs.syariah.ledger.TransactionType;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.shared.Money;
import id.cbs.syariah.staff.StaffTokens;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What the EOD tests share (issue #21): two tenants with the synthetic ledger (synthetic, not for
 * production), and a stand-in for a module that keeps a subledger.
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(EodTest.Config.class)
abstract class EodTest {

    static final String A = "ujea";
    static final String B = "ujeb";
    /** A Friday. */
    static final LocalDate FRIDAY = LocalDate.of(2020, 1, 3);
    static final LocalDate MONDAY = LocalDate.of(2020, 1, 6);
    static final LocalDate TUESDAY = LocalDate.of(2020, 1, 7);
    static final StaffTokens TOKENS = new StaffTokens();

    /** A product as its own module would keep it: what each tenant's accounts hold, by home branch. */
    static class TestProduct implements SubledgerTotals, SubledgerReversal {

        record Movement(String branch, Money amount) {}

        final Map<String, Map<String, Money>> balances = new ConcurrentHashMap<>();
        /** What each journal added, by tenant and journal number. */
        final Map<String, Movement> movements = new ConcurrentHashMap<>();
        final Map<String, Runnable> whenAsked = new ConcurrentHashMap<>();
        private final CurrentTenant currentTenant;

        TestProduct(CurrentTenant currentTenant) {
            this.currentTenant = currentTenant;
        }

        @Override
        public String product() {
            return LedgerTestData.TEST_PRODUCT;
        }

        @Override
        public List<BranchTotal> totals() {
            var tenant = currentTenant.require();
            whenAsked.getOrDefault(tenant, () -> {}).run();
            return balances.getOrDefault(tenant, Map.of()).entrySet().stream()
                    .map(e -> new BranchTotal(e.getKey(), Side.CREDIT, e.getValue())).toList();
        }

        @Override
        public String name() {
            return product();
        }

        /** Takes effect with the commit, as rows of its own would. */
        @Override
        public void undo(ReversedJournal journal) {
            var tenant = currentTenant.require();
            var movement = movements.get(tenant + journal.number());
            if (movement != null) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        add(tenant, movement.branch(), movement.amount().negate());
                    }
                });
            }
        }

        void add(String tenant, String branch, Money amount) {
            balances.computeIfAbsent(tenant, t -> new ConcurrentHashMap<>()).merge(branch, amount, Money::plus);
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        TestProduct testProduct(CurrentTenant currentTenant) {
            return new TestProduct(currentTenant);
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
    Ledger ledger;

    @Autowired
    TestProduct testProduct;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        cleanUp();
        LedgerTestData.tenant(A, FRIDAY);
        LedgerTestData.tenant(B, FRIDAY);
        LedgerTestData.testProduct(A);
        LedgerTestData.testProduct(B);
    }

    @AfterEach
    void cleanUp() {
        testProduct.whenAsked.clear();
        // No run may outlive its test: it would write into the next one's data.
        await().atMost(Duration.ofSeconds(20)).until(() -> locks() == 0);
        testProduct.balances.clear();
        testProduct.movements.clear();
        owner.execute("truncate audit_record");
        owner.execute("delete from approval_request where tenant_id in (?, ?)", A, B);
        LedgerTestData.reset(A, B);
    }

    long locks() {
        return (Long) owner.fetchValue("select count(*) from pg_stat_activity where application_name = 'cbs-syariah EOD run'");
    }

    static StaffUser hq1(String tenant) {
        return staff(tenant, tenant + ".hq1", "001", StaffRole.HQ);
    }

    static StaffUser hq2(String tenant) {
        return staff(tenant, tenant + ".hq2", "001", StaffRole.HQ);
    }

    static StaffUser teller(String tenant) {
        return staff(tenant, tenant + ".teller", "002", StaffRole.TELLER);
    }

    static String bearer(StaffUser staff) {
        return TOKENS.bearer(staff.tenantId(), staff.username(), staff.branchCode(),
                staff.roles().stream().map(r -> r.name().toLowerCase()).toArray(String[]::new));
    }

    ResultActions ask(StaffUser maker, LocalDate businessDate, LocalDate next) throws Exception {
        return mvc.perform(post("/api/eod/runs").header("Authorization", bearer(maker)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"businessDate\": \"%s\", \"nextBusinessDate\": \"%s\"}".formatted(businessDate, next)));
    }

    long asked(String tenant, LocalDate businessDate, LocalDate next) throws Exception {
        var body = ask(hq1(tenant), businessDate, next).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.approvalRequestId")).longValue();
    }

    /** HQ asks for the journal to be reversed; returns the Approval Request's id. */
    long askedToReverse(String tenant, long number) throws Exception {
        var body = mvc.perform(post("/api/journals/{number}/reversals", number).header("Authorization", bearer(hq1(tenant)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"Salah catat\"}"))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.approvalRequestId")).longValue();
    }

    ResultActions approve(StaffUser checker, long approvalRequestId) throws Exception {
        return mvc.perform(post("/api/approvals/{id}/approve", approvalRequestId).header("Authorization", bearer(checker)));
    }

    ResultActions fetch(StaffUser staff, String path) throws Exception {
        return mvc.perform(get(path).header("Authorization", bearer(staff)));
    }

    /** Asks for a run, approves it, and returns its id without waiting for it. */
    long start(String tenant, LocalDate businessDate, LocalDate next) throws Exception {
        approve(hq2(tenant), asked(tenant, businessDate, next)).andExpect(status().isOk());
        return latestRun(tenant).get("id", Long.class);
    }

    /** As {@link #start}, and waits until the run has ended. */
    Record close(String tenant, LocalDate businessDate, LocalDate next) throws Exception {
        return awaitEnd(start(tenant, businessDate, next));
    }

    Record awaitEnd(long run) {
        await().atMost(Duration.ofSeconds(20)).until(() -> !statusOf(run).equals("RUNNING"));
        return run(run);
    }

    Record run(long id) {
        return owner.fetchSingle("select * from eod_run where id = ?", id);
    }

    String statusOf(long run) {
        return run(run).get("status", String.class);
    }

    Record latestRun(String tenant) {
        return owner.fetchSingle("select * from eod_run where tenant_id = ? order by id desc limit 1", tenant);
    }

    LocalDate businessDate(String tenant) {
        return owner.fetchSingle("select business_date from business_date where tenant_id = ?", tenant).get(0, LocalDate.class);
    }

    boolean held(String tenant) {
        return (Boolean) owner.fetchValue("select eod_running from business_date where tenant_id = ?", tenant);
    }

    /** A cash deposit as the product's module would make it: account balance and journal, or neither. */
    long deposit(String tenant, String key, String branch, String rupiah) {
        long number = callAs(teller(tenant), () -> tx.execute(s -> ledger.post(posting(key, branch, rupiah)))).number();
        testProduct.add(tenant, branch, Money.of(rupiah));
        testProduct.movements.put(tenant + number, new TestProduct.Movement(branch, Money.of(rupiah)));
        return number;
    }

    static Posting posting(String key, String branch, String rupiah) {
        return new Posting(TransactionType.TABUNGAN_CASH_DEPOSIT, LedgerTestData.TEST_PRODUCT, key, "TAB-" + key,
                List.of(new PostingAmount("CASH", "002", Money.of(rupiah)),
                        new PostingAmount("CUSTOMER_ACCOUNT", branch, Money.of(rupiah))));
    }

    /** The snapshot of one date, as "account branch" to balance. */
    Map<String, BigDecimal> snapshot(String tenant, LocalDate date) {
        return owner.fetch("select gl_account_code || ' ' || branch_code, balance from gl_balance_snapshot"
                + " where tenant_id = ? and business_date = ?", tenant, date)
                .intoMap(r -> r.get(0, String.class), r -> r.get(1, BigDecimal.class));
    }

    /** What the snapshot should hold: every line up to the date, added up independently of the code under test. */
    Map<String, BigDecimal> linesUpTo(String tenant, LocalDate date) {
        return owner.fetch("select l.gl_account_code || ' ' || l.branch_code,"
                + " sum(case when l.side = 'DEBIT' then l.amount else -l.amount end)"
                + " from journal j join journal_line l on l.tenant_id = j.tenant_id and l.journal_number = j.number"
                + " where j.tenant_id = ? and j.business_date <= ? group by 1", tenant, date)
                .intoMap(r -> r.get(0, String.class), r -> r.get(1, BigDecimal.class));
    }

    void assertClosed(Record run, String tenant, LocalDate closed, LocalDate next) {
        assertThat(run.get("status")).as("run %s", run).isEqualTo("COMPLETED");
        assertThat(businessDate(tenant)).isEqualTo(next);
        assertThat(held(tenant)).isFalse();
        assertThat(snapshot(tenant, closed)).isEqualTo(linesUpTo(tenant, closed));
    }
}
