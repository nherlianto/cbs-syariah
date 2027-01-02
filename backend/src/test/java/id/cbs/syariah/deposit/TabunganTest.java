package id.cbs.syariah.deposit;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.ledger.Ledger;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.shared.Money;
import id.cbs.syariah.staff.StaffTokens;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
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
 * What the tabungan tests share (issue #53): two tenants with branches 001 to 003, the synthetic ledger, and in
 * each the product UJI with a minimum first deposit of 100 and a minimum balance of 20. In tenant A the customers
 * {@link #CIF} (branch 002), {@link #HIGH} (branch 002, high risk) and {@link #OTHER} (branch 001), and in tenant B
 * one with the same number as {@link #CIF}.
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(TabunganTest.Tokens.class)
abstract class TabunganTest {

    static final String A = "ujta";
    static final String B = "ujtb";
    /** A Friday. */
    static final LocalDate DAY_1 = LocalDate.of(2020, 1, 3);
    static final LocalDate DAY_2 = LocalDate.of(2020, 1, 6);
    static final LocalDate DAY_3 = LocalDate.of(2020, 1, 7);
    static final String CIF = "0000000001";
    static final String HIGH = "0000000002";
    static final String OTHER = "0000000003";
    /** The first two numbers a tenant gives; the check digits are worked out by hand. */
    static final String ACCOUNT = "000000000018";
    static final String ACCOUNT_2 = "000000000026";
    static final StaffTokens TOKENS = new StaffTokens();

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
    TabunganCash cash;

    @Autowired
    Ledger ledger;

    @Autowired
    DSLContext dsl;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        cleanUp();
        for (var tenant : List.of(A, B)) {
            TabunganTestData.tenant(tenant, DAY_1);
            TabunganTestData.product(tenant, "UJI", 1, "100", "20");
            TabunganTestData.customer(tenant, CIF, "002", "LOW");
        }
        TabunganTestData.customer(A, HIGH, "002", "HIGH");
        TabunganTestData.customer(A, OTHER, "001", "LOW");
    }

    @AfterEach
    void cleanUp() {
        // No EOD run may outlive its test: it would write into the next one's data.
        await().atMost(Duration.ofSeconds(20)).until(() -> (Long) owner.fetchValue(
                "select count(*) from pg_stat_activity where application_name = 'cbs-syariah EOD run'") == 0);
        owner.execute("truncate audit_record");
        TabunganTestData.reset(A, B);
    }

    static StaffUser teller(String tenant) {
        return staff(tenant, tenant + ".teller", "002", StaffRole.TELLER);
    }

    static StaffUser supervisor(String tenant) {
        return staff(tenant, tenant + ".spv", "002", StaffRole.SUPERVISOR);
    }

    static StaffUser hq(String tenant) {
        return staff(tenant, tenant + ".hq", "001", StaffRole.HQ);
    }

    static StaffUser hq2(String tenant) {
        return staff(tenant, tenant + ".hq2", "001", StaffRole.HQ);
    }

    static StaffUser dps(String tenant) {
        return staff(tenant, tenant + ".dps", "001", StaffRole.DPS);
    }

    static String bearer(StaffUser staff) {
        return TOKENS.bearer(staff.tenantId(), staff.username(), staff.branchCode(),
                staff.roles().stream().map(r -> r.name().toLowerCase()).toArray(String[]::new));
    }

    ResultActions send(StaffUser staff, String path, String body) throws Exception {
        return mvc.perform(post(path).header("Authorization", bearer(staff)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions fetch(StaffUser staff, String path) throws Exception {
        return mvc.perform(get(path).header("Authorization", bearer(staff)));
    }

    static String opening(String cifNumber, String productCode) {
        return "{\"cifNumber\": \"%s\", \"productCode\": \"%s\", \"akadConfirmed\": true}".formatted(cifNumber, productCode);
    }

    static long id(ResultActions asked) throws Exception {
        var answer = asked.andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(answer, "$.approvalRequestId")).longValue();
    }

    ResultActions approve(StaffUser checker, long request) throws Exception {
        return send(checker, "/api/approvals/" + request + "/approve", "");
    }

    /** Asks for an account of the product UJI and approves it; returns its number. */
    String open(String tenant, String cifNumber) throws Exception {
        var branch = owner.fetchValue("select home_branch_code from customer where tenant_id = ? and cif_number = ?", tenant, cifNumber);
        long request = id(send(staff(tenant, tenant + ".pembuka", (String) branch, StaffRole.TELLER), "/api/tabungan", opening(cifNumber, "UJI")));
        approve(hq(tenant), request).andExpect(status().isOk());
        return (String) owner.fetchValue("select account_number from tabungan_account where tenant_id = ? and approval_request_id = ?",
                tenant, request);
    }

    MovementResult deposit(StaffUser staff, String account, String amount, String key) {
        return callAs(staff, () -> tx.execute(s -> cash.deposit(new CashMovement(account, Money.of(amount), staff.branchCode(), key))));
    }

    MovementResult withdraw(StaffUser staff, String account, String amount, String key) {
        return callAs(staff, () -> tx.execute(s -> cash.withdraw(new CashMovement(account, Money.of(amount), staff.branchCode(), key))));
    }

    long askedToReverse(String tenant, long journal) throws Exception {
        return id(send(hq(tenant), "/api/journals/" + journal + "/reversals", "{\"reason\": \"Salah catat\"}"));
    }

    void businessDate(String tenant, LocalDate date) {
        owner.execute("update business_date set business_date = ? where tenant_id = ?", date, tenant);
    }

    /** Runs EOD through its API and waits for its end. */
    Record close(String tenant, LocalDate date, LocalDate next) throws Exception {
        long request = id(send(hq(tenant), "/api/eod/runs",
                "{\"businessDate\": \"%s\", \"nextBusinessDate\": \"%s\"}".formatted(date, next)));
        approve(hq2(tenant), request).andExpect(status().isOk());
        await().atMost(Duration.ofSeconds(20)).until(() -> !latestRun(tenant).get("status").equals("RUNNING"));
        return latestRun(tenant);
    }

    Record latestRun(String tenant) {
        return owner.fetchSingle("select * from eod_run where tenant_id = ? order by id desc limit 1", tenant);
    }

    BigDecimal balance(String tenant, String account) {
        return (BigDecimal) owner.fetchValue("select balance from tabungan_account where tenant_id = ? and account_number = ?", tenant, account);
    }

    Result<Record> movements(String tenant, String account) {
        return owner.fetch("select * from tabungan_movement where tenant_id = ? and account_number = ? order by sequence", tenant, account);
    }

    long count(String table, String tenant) {
        return (Long) owner.fetchValue("select count(*) from " + table + " where tenant_id = ?", tenant);
    }

    String requestStatus(long id) {
        return (String) owner.fetchValue("select status from approval_request where id = ?", id);
    }

    /** What the control account of tabungan wadiah holds in each branch, as the customers' money: credit is positive. */
    List<String> controlAccount(String tenant) {
        return owner.fetch("select l.branch_code || ' ' || sum(case when l.side = 'CREDIT' then l.amount else -l.amount end) from journal_line l"
                + " join control_account c on c.tenant_id = l.tenant_id and c.gl_account_code = l.gl_account_code"
                + " where l.tenant_id = ? and c.product = 'TABUNGAN_WADIAH' group by l.branch_code order by 1", tenant).getValues(0, String.class);
    }

    void awaitLockWaits(int waiting) {
        await().atMost(Duration.ofSeconds(8)).pollInterval(Duration.ofMillis(25)).until(() ->
                (Long) owner.fetchValue("select count(*) from pg_stat_activity where wait_event_type = 'Lock'") == waiting);
    }
}
