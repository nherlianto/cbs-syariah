package id.cbs.syariah.ledger;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.shared.Money;
import id.cbs.syariah.staff.StaffTokens;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Result;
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
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What the tests of reversals share (issue #20): two tenants with the synthetic ledger (synthetic, not for
 * production), and two stand-ins for the modules that keep records beside the journals.
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(ReversalTest.Config.class)
abstract class ReversalTest {

    static final String A = "ujra";
    static final String B = "ujrb";
    static final LocalDate DAY_1 = LocalDate.of(2020, 1, 3);
    static final LocalDate DAY_2 = LocalDate.of(2020, 1, 6);
    static final String BODY = "{\"reason\": \"Salah cabang\"}";
    static final StaffTokens TOKENS = new StaffTokens();

    /**
     * A module with records of its own. What it does is given by the test; by default it notes the journal as a
     * branch of its tenant, the one table that the application may write and that means nothing here.
     */
    static class Keeper implements SubledgerReversal {

        final List<ReversedJournal> asked = new ArrayList<>();
        Consumer<ReversedJournal> also = j -> {};
        private final String name;
        private final String prefix;
        private final DSLContext dsl;

        Keeper(String name, String prefix, DSLContext dsl) {
            this.name = name;
            this.prefix = prefix;
            this.dsl = dsl;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void undo(ReversedJournal journal) {
            asked.add(journal);
            dsl.execute("insert into branch (code, name) values (?, 'Catatan uji')", prefix + journal.number());
            also.accept(journal);
        }

        void reset() {
            asked.clear();
            also = j -> {};
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        Keeper productKeeper(DSLContext dsl) {
            return new Keeper(LedgerTestData.TEST_PRODUCT, "90", dsl);
        }

        @Bean
        Keeper tellerKeeper(DSLContext dsl) {
            return new Keeper("KAS_TELLER", "80", dsl);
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
    Keeper productKeeper;

    @Autowired
    Keeper tellerKeeper;

    @Autowired
    DSLContext dsl;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        cleanUp();
        LedgerTestData.tenant(A, DAY_1);
        LedgerTestData.tenant(B, DAY_1);
        LedgerTestData.testProduct(A);
        LedgerTestData.testProduct(B);
    }

    @AfterEach
    void cleanUp() {
        productKeeper.reset();
        tellerKeeper.reset();
        owner.execute("truncate audit_record");
        owner.execute("delete from approval_request where tenant_id in (?, ?)", A, B);
        LedgerTestData.reset(A, B);
    }

    static StaffUser teller(String tenant) {
        return staff(tenant, tenant + ".teller", "002", StaffRole.TELLER);
    }

    /** Works at branch 003, where no test posts a journal unless it says so. */
    static StaffUser accounting(String tenant) {
        return staff(tenant, tenant + ".akuntansi", "003", StaffRole.ACCOUNTING);
    }

    static StaffUser hq(String tenant) {
        return staff(tenant, tenant + ".hq", "001", StaffRole.HQ);
    }

    static String bearer(StaffUser staff) {
        return TOKENS.bearer(staff.tenantId(), staff.username(), staff.branchCode(),
                staff.roles().stream().map(r -> r.name().toLowerCase()).toArray(String[]::new));
    }

    static Posting posting(String key, String cashBranch, String accountBranch, String rupiah) {
        return new Posting(TransactionType.TABUNGAN_CASH_DEPOSIT, LedgerTestData.TEST_PRODUCT, key, "TAB-" + key,
                List.of(new PostingAmount("CASH", cashBranch, Money.of(rupiah)),
                        new PostingAmount("CUSTOMER_ACCOUNT", accountBranch, Money.of(rupiah))));
    }

    PostedJournal postAs(StaffUser staff, Posting posting) {
        return callAs(staff, () -> tx.execute(s -> ledger.post(posting)));
    }

    /** A deposit at branch 002 for a customer of the same branch. */
    long deposit(String tenant, String key) {
        return postAs(teller(tenant), posting(key, "002", "002", "1500.50")).number();
    }

    ResultActions ask(StaffUser maker, Object number, String body) throws Exception {
        return mvc.perform(post("/api/journals/{number}/reversals", number).header("Authorization", bearer(maker))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    long asked(StaffUser maker, long number) throws Exception {
        var body = ask(maker, number, BODY).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.approvalRequestId")).longValue();
    }

    ResultActions approve(StaffUser checker, long request) throws Exception {
        return mvc.perform(post("/api/approvals/{id}/approve", request).header("Authorization", bearer(checker)));
    }

    /** ACCOUNTING asks and HQ approves; returns the reversal's number. */
    long reverse(String tenant, long number) throws Exception {
        approve(hq(tenant), asked(accounting(tenant), number)).andExpect(status().isOk());
        return owner.fetchSingle("select number from journal where tenant_id = ? and reverses = ?", tenant, number).get(0, Long.class);
    }

    ResultActions fetch(StaffUser staff, String path) throws Exception {
        return mvc.perform(get(path).header("Authorization", bearer(staff)));
    }

    String statusOf(long request) {
        return (String) owner.fetchValue("select status from approval_request where id = ?", request);
    }

    void businessDate(String tenant, LocalDate date) {
        owner.execute("update business_date set business_date = ? where tenant_id = ?", date, tenant);
    }

    Record journal(String tenant, long number) {
        return owner.fetchSingle("select * from journal where tenant_id = ? and number = ?", tenant, number);
    }

    Result<Record> lines(String tenant, long number) {
        return owner.fetch("select * from journal_line where tenant_id = ? and journal_number = ? order by line_number", tenant, number);
    }

    long journals(String tenant) {
        return (Long) owner.fetchValue("select count(*) from journal where tenant_id = ?", tenant);
    }

    /** How many notes the keepers left that were committed. */
    long notes(String tenant) {
        return (Long) owner.fetchValue("select count(*) from branch where tenant_id = ? and name = 'Catatan uji'", tenant);
    }
}
