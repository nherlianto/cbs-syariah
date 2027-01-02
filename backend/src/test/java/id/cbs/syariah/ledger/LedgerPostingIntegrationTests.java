package id.cbs.syariah.ledger;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.callAsPlatformOperator;
import static id.cbs.syariah.security.TestStaff.runAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.security.TenantScope;
import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Issue #19: the ledger's posting API against real Postgres, connected as the non-owner
 * {@value TestDatabase#APP_ROLE} with row-level security, using the synthetic chart of accounts and
 * templates (synthetic, not for production). The business dates are not the wall-clock date.
 */
@SpringBootTest
class LedgerPostingIntegrationTests {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    static final String TENANT_A = "ujla";
    static final String TENANT_B = "ujlb";
    static final LocalDate BUSINESS_DATE = LocalDate.of(2020, 1, 2);
    static final LocalDate BUSINESS_DATE_B = LocalDate.of(2021, 6, 30);
    /** A teller at branch 002, where the cash moves. */
    static final StaffUser TELLER_A = staff(TENANT_A, "ujla.teller", "002", StaffRole.TELLER);
    static final StaffUser TELLER_B = staff(TENANT_B, "ujlb.teller", "002", StaffRole.TELLER);

    // Synthetic COA codes (db/dev/R__dev_seed_ledger.sql).
    static final String KAS_TELLER = "101.02";
    static final String RAK = "190.01";
    static final String TABUNGAN_WADIAH = "210.01";
    static final String TABUNGAN_MUDHARABAH = "220.01";

    @Autowired
    Ledger ledger;

    @Autowired
    DSLContext dsl;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    TenantScope tenantScope;

    /** The table owner, which bypasses row-level security: for arranging and checking data only. */
    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        LedgerTestData.reset(TENANT_A, TENANT_B);
        LedgerTestData.tenant(TENANT_A, BUSINESS_DATE);
        LedgerTestData.tenant(TENANT_B, BUSINESS_DATE_B);
    }

    @AfterEach
    void cleanUp() {
        LedgerTestData.reset(TENANT_A, TENANT_B);
    }

    static Posting deposit(String product, String key, String reference, PostingAmount... amounts) {
        return new Posting(TransactionType.TABUNGAN_CASH_DEPOSIT, product, key, reference, List.of(amounts));
    }

    static Posting wadiahDeposit(String key, String cashBranch, String accountBranch, String rupiah) {
        return deposit("TABUNGAN_WADIAH", key, "TAB-" + key,
                new PostingAmount("CASH", cashBranch, Money.of(rupiah)),
                new PostingAmount("CUSTOMER_ACCOUNT", accountBranch, Money.of(rupiah)));
    }

    PostedJournal postAs(StaffUser staff, Posting posting) {
        return callAs(staff, () -> tx.execute(s -> ledger.post(posting)));
    }

    long post(StaffUser staff, Posting posting) {
        return postAs(staff, posting).number();
    }

    Result<Record> journals(String tenant) {
        return owner.fetch("select * from journal where tenant_id = ? order by number", tenant);
    }

    Result<Record> lines(String tenant, long number) {
        return owner.fetch("select * from journal_line where tenant_id = ? and journal_number = ? order by line_number",
                tenant, number);
    }

    Long counter(String tenant) {
        return owner.fetchOptional("select last_number from journal_counter where tenant_id = ?", tenant)
                .map(r -> r.get(0, Long.class))
                .orElse(null);
    }

    // AC3: post by transaction type, product, key, reference and amounts by role; GL accounts from the template

    @Test
    void postsABalancedJournalFromTheTemplateAndReturnsItsNumber() {
        long number = post(TELLER_A, wadiahDeposit("k1", "002", "002", "150000.50"));

        assertThat(number).isEqualTo(1);
        assertThat(lines(TENANT_A, 1)).extracting(
                        r -> r.get("line_number", Integer.class), r -> r.get("role", String.class),
                        r -> r.get("gl_account_code", String.class), r -> r.get("branch_code", String.class),
                        r -> r.get("side", String.class), r -> r.get("amount", BigDecimal.class))
                .containsExactly(
                        tuple(1, "CASH", KAS_TELLER, "002", "DEBIT", new BigDecimal("150000.50")),
                        tuple(2, "CUSTOMER_ACCOUNT", TABUNGAN_WADIAH, "002", "CREDIT", new BigDecimal("150000.50")));
    }

    @Test
    void theProductSelectsTheTemplateAndSoTheControlAccount() {
        long wadiah = post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"));
        long mudharabah = post(TELLER_A, deposit("TABUNGAN_MUDHARABAH", "k2", "TAB-2",
                new PostingAmount("CASH", "002", Money.of(100)), new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(100))));

        assertThat(lines(TENANT_A, wadiah).getValues("gl_account_code", String.class)).containsExactly(KAS_TELLER, TABUNGAN_WADIAH);
        assertThat(lines(TENANT_A, mudharabah).getValues("gl_account_code", String.class))
                .containsExactly(KAS_TELLER, TABUNGAN_MUDHARABAH);
        assertThat(journals(TENANT_A).getValues("product", String.class)).containsExactly("TABUNGAN_WADIAH", "TABUNGAN_MUDHARABAH");
    }

    @Test
    void aWithdrawalDebitsTheCustomerAccountAndCreditsCash() {
        long number = post(TELLER_A, new Posting(TransactionType.TABUNGAN_CASH_WITHDRAWAL, "TABUNGAN_MUDHARABAH", "w1", "TAB-W1",
                List.of(new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(75)), new PostingAmount("CASH", "002", Money.of(75)))));

        assertThat(lines(TENANT_A, number)).extracting(r -> r.get("role"), r -> r.get("gl_account_code"), r -> r.get("side"))
                .containsExactly(tuple("CUSTOMER_ACCOUNT", TABUNGAN_MUDHARABAH, "DEBIT"), tuple("CASH", KAS_TELLER, "CREDIT"));
        assertThat(journals(TENANT_A).getValues("transaction_type", String.class)).containsExactly("TABUNGAN_CASH_WITHDRAWAL");
    }

    @Test
    void theTemplateVersionInForceOnTheBusinessDateIsUsedAndRecorded() {
        // Version 2 moves wadiah deposits to another account from 2020-01-03; version 3 is not yet in force then.
        owner.execute("insert into gl_account (tenant_id, code, name) values (?, 'UJI.BARU', 'Tabungan Wadiah Baru')", TENANT_A);
        for (var version : List.of(List.of("2", "2020-01-03", "UJI.BARU"), List.of("3", "2020-02-01", KAS_TELLER))) {
            owner.execute("insert into journal_template (tenant_id, transaction_type, product, version, effective_from)"
                    + " values (?, 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', ?::int, ?::date)", TENANT_A, version.get(0), version.get(1));
            owner.execute("insert into journal_template_line (tenant_id, transaction_type, product, version, role, side, gl_account_code)"
                    + " values (?, 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', ?::int, 'CASH', 'DEBIT', ?),"
                    + " (?, 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', ?::int, 'CUSTOMER_ACCOUNT', 'CREDIT', ?)",
                    TENANT_A, version.get(0), KAS_TELLER, TENANT_A, version.get(0), version.get(2));
        }

        long onTheSecond = post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"));
        owner.execute("update business_date set business_date = date '2020-01-03' where tenant_id = ?", TENANT_A);
        long onTheThird = post(TELLER_A, wadiahDeposit("k2", "002", "002", "100"));

        assertThat(journals(TENANT_A).getValues("template_version", Integer.class)).containsExactly(1, 2);
        assertThat(lines(TENANT_A, onTheSecond).getValues("gl_account_code", String.class)).containsExactly(KAS_TELLER, TABUNGAN_WADIAH);
        assertThat(lines(TENANT_A, onTheThird).getValues("gl_account_code", String.class)).containsExactly(KAS_TELLER, "UJI.BARU");
    }

    /** A later version may be dated earlier; what counts is the effective date, not the version number. */
    @Test
    void theLatestEffectiveDateWinsOverTheHighestVersion() {
        for (var version : List.of(List.of("2", "2020-01-02", "UJI.V2"), List.of("3", "2019-12-01", "UJI.V3"))) {
            owner.execute("insert into gl_account (tenant_id, code, name) values (?, ?, 'Uji')", TENANT_A, version.get(2));
            owner.execute("insert into journal_template (tenant_id, transaction_type, product, version, effective_from)"
                    + " values (?, 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', ?::int, ?::date)", TENANT_A, version.get(0), version.get(1));
            owner.execute("insert into journal_template_line (tenant_id, transaction_type, product, version, role, side, gl_account_code)"
                    + " values (?, 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', ?::int, 'CASH', 'DEBIT', ?),"
                    + " (?, 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', ?::int, 'CUSTOMER_ACCOUNT', 'CREDIT', ?)",
                    TENANT_A, version.get(0), KAS_TELLER, TENANT_A, version.get(0), version.get(2));
        }

        long number = post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"));

        assertThat(journals(TENANT_A).getValues("template_version", Integer.class)).containsExactly(2);
        assertThat(lines(TENANT_A, number).getValues("gl_account_code", String.class)).containsExactly(KAS_TELLER, "UJI.V2");
    }

    @Test
    void aTransactionTypeOrProductWithoutATemplateIsRejected() {
        assertThatThrownBy(() -> post(TELLER_A, new Posting(new TransactionType("DEPOSITO_PLACEMENT"), "TABUNGAN_WADIAH", "k1",
                        "r1", List.of(new PostingAmount("CASH", "002", Money.of(1)), new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(1))))))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("No journal template");
        assertThatThrownBy(() -> post(TELLER_A, deposit("DEPOSITO_MUDHARABAH", "k1", "r1",
                        new PostingAmount("CASH", "002", Money.of(1)), new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(1)))))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("No journal template");

        assertThat(journals(TENANT_A)).isEmpty();
    }

    @Test
    void aTemplateThatTakesEffectAfterTheBusinessDateIsNotUsed() {
        owner.execute("update journal_template set effective_from = date '2020-01-03' where tenant_id = ?", TENANT_A);

        assertThatThrownBy(() -> post(TELLER_A, wadiahDeposit("k1", "002", "002", "100")))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("No journal template");
    }

    @Test
    void aTemplateTakesEffectOnItsEffectiveDate() {
        owner.execute("update journal_template set effective_from = ? where tenant_id = ?", BUSINESS_DATE, TENANT_A);

        assertThat(post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"))).isEqualTo(1);
    }

    @Test
    void aBranchTheTenantDoesNotHaveIsRejected() {
        assertThatThrownBy(() -> post(TELLER_A, wadiahDeposit("k1", "009", "002", "100")))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("009");

        assertThat(journals(TENANT_A)).isEmpty();
    }

    @Test
    void zeroAndNegativeAmountsAreRejected() {
        for (var amount : List.of("0", "-100")) {
            assertThatThrownBy(() -> post(TELLER_A, wadiahDeposit("k1", "002", "002", amount)))
                    .as(amount)
                    .isInstanceOf(PostingRejectedException.class)
                    .hasMessageContaining("not positive");
        }

        assertThat(journals(TENANT_A)).isEmpty();
        assertThat(post(TELLER_A, wadiahDeposit("k1", "002", "002", "0.01"))).isEqualTo(1);
    }

    @Test
    void aRoleTheTemplateDoesNotHaveIsRejected() {
        assertThatThrownBy(() -> post(TELLER_A, deposit("TABUNGAN_WADIAH", "k1", "r1",
                        new PostingAmount("CASH", "002", Money.of(1)), new PostingAmount("ROUNDING", "002", Money.of(1)))))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("ROUNDING");

        assertThat(journals(TENANT_A)).isEmpty();
    }

    @Test
    void aJournalAcrossBranchesIsRejectedWhenTheTenantHasNoRakAccount() {
        owner.execute("update gl_account set purpose = null where tenant_id = ?", TENANT_A);

        assertThatThrownBy(() -> post(TELLER_A, wadiahDeposit("k1", "002", "001", "100")))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("RAK");

        assertThat(journals(TENANT_A)).isEmpty();
    }

    @Test
    void postingNeedsTheCallersTransaction() {
        assertThatThrownBy(() -> callAs(TELLER_A, () -> ledger.post(wadiahDeposit("k1", "002", "002", "100"))))
                .isInstanceOf(IllegalTransactionStateException.class);

        assertThat(journals(TENANT_A)).isEmpty();
    }

    @Test
    void postingWithoutATenantFails() {
        assertThatThrownBy(() -> callAsPlatformOperator("platform.op1",
                        () -> tx.execute(s -> ledger.post(wadiahDeposit("k1", "002", "002", "100")))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no tenant");
        assertThatThrownBy(() -> tx.execute(s -> ledger.post(wadiahDeposit("k1", "002", "002", "100"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no tenant");

        assertThat(owner.fetchCount(org.jooq.impl.DSL.table("journal"))).isZero();
    }

    /** C2 of the spec: work with a tenant but no login, such as EOD, cannot post until #21 adds a system actor. */
    @Test
    void postingInATenantWithoutAStaffMemberFails() {
        assertThatThrownBy(() -> tenantScope.callInTenant(TENANT_A,
                        () -> tx.execute(s -> ledger.post(wadiahDeposit("k1", "002", "002", "100")))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("staff");

        assertThat(owner.fetchCount(org.jooq.impl.DSL.table("journal"))).isZero();
    }

    // AC4: idempotency

    @Test
    void postingAgainWithTheSameKeyReturnsTheExistingJournalAndPostsNothing() {
        var posted = postAs(TELLER_A, wadiahDeposit("setoran-1", "002", "002", "100"));
        var retried = postAs(TELLER_A, wadiahDeposit("setoran-1", "002", "002", "100"));
        long first = posted.number();
        long again = retried.number();
        assertThat(posted.alreadyPosted()).isFalse();
        assertThat(retried.alreadyPosted()).isTrue();
        long next = post(TELLER_A, wadiahDeposit("setoran-2", "002", "002", "100"));

        assertThat(again).isEqualTo(first);
        assertThat(next).isEqualTo(first + 1);
        assertThat(journals(TENANT_A).getValues("idempotency_key", String.class)).containsExactly("setoran-1", "setoran-2");
        assertThat(owner.fetchCount(org.jooq.impl.DSL.table("journal_line"))).isEqualTo(4);
        assertThat(counter(TENANT_A)).isEqualTo(2);
    }

    /** The retry may come after EOD, under a newer template version, and from someone else. */
    @Test
    void aRetryOnALaterBusinessDateByAnotherStaffMemberReturnsTheFirstJournal() {
        post(TELLER_A, wadiahDeposit("setoran-1", "002", "001", "100"));
        owner.execute("update business_date set business_date = ? where tenant_id = ?", BUSINESS_DATE.plusDays(1), TENANT_A);
        owner.execute("insert into journal_template (tenant_id, transaction_type, product, version, effective_from)"
                + " values (?, 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 2, ?)", TENANT_A, BUSINESS_DATE.plusDays(1));

        var retried = postAs(staff(TENANT_A, "ujla.spv", "001", StaffRole.SUPERVISOR),
                wadiahDeposit("setoran-1", "002", "001", "100"));

        assertThat(retried).isEqualTo(new PostedJournal(1, true));
        var journal = journals(TENANT_A);
        assertThat(journal).hasSize(1);
        assertThat(journal.get(0).get("business_date", LocalDate.class)).isEqualTo(BUSINESS_DATE);
        assertThat(journal.get(0).get("posted_by", String.class)).isEqualTo("ujla.teller");
    }

    @Test
    void reusingAKeyForADifferentPostingIsRejected() {
        post(TELLER_A, wadiahDeposit("setoran-1", "002", "002", "100"));

        assertThatThrownBy(() -> post(TELLER_A, deposit("TABUNGAN_WADIAH", "setoran-1", "LAIN",
                        new PostingAmount("CASH", "002", Money.of(100)), new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(100)))))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("idempotency key");
        assertThatThrownBy(() -> post(TELLER_A, new Posting(TransactionType.TABUNGAN_CASH_WITHDRAWAL, "TABUNGAN_WADIAH", "setoran-1",
                        "TAB-setoran-1", List.of(new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(100)),
                                new PostingAmount("CASH", "002", Money.of(100))))))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("idempotency key");
        assertThatThrownBy(() -> post(TELLER_A, deposit("TABUNGAN_MUDHARABAH", "setoran-1", "TAB-setoran-1",
                        new PostingAmount("CASH", "002", Money.of(100)), new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(100)))))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("idempotency key");

        assertThat(journals(TENANT_A)).hasSize(1);
        assertThat(counter(TENANT_A)).isEqualTo(1);
    }

    /** The second call finds no journal with the key, waits for the counter, and must look again once it has it. */
    @Test
    void aDifferentPostingWithAKeyAnotherTransactionIsPostingIsRejected() throws Exception {
        var second = new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CompletableFuture<Long>>();

        runAs(TELLER_A, () -> tx.executeWithoutResult(s -> {
            ledger.post(wadiahDeposit("setoran-1", "002", "002", "100"));
            second.set(java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> post(TELLER_A, wadiahDeposit("setoran-1", "002", "002", "999"))));
            awaitAWaitingBackend();
        }));

        assertThatThrownBy(() -> second.get().get(30, java.util.concurrent.TimeUnit.SECONDS))
                .cause().isInstanceOf(PostingRejectedException.class).hasMessageContaining("idempotency key");
        assertThat(journals(TENANT_A)).hasSize(1);
        assertThat(lines(TENANT_A, 1).getValues("amount", BigDecimal.class)).containsOnly(new BigDecimal("100.00"));
    }

    /** Returns once another connection waits for a lock. */
    void awaitAWaitingBackend() {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(20);
        while (owner.fetchSingle("select count(*) from pg_locks where not granted").get(0, Long.class) == 0) {
            assertThat(System.nanoTime()).as("the second posting never waited").isLessThan(deadline);
            java.util.concurrent.locks.LockSupport.parkNanos(20_000_000);
        }
    }

    @Test
    void reusingAKeyWithDifferentAmountsOrBranchesIsRejected() {
        post(TELLER_A, wadiahDeposit("setoran-1", "002", "002", "100"));

        for (var different : List.of(
                wadiahDeposit("setoran-1", "002", "002", "100.01"),
                wadiahDeposit("setoran-1", "002", "001", "100"),
                deposit("TABUNGAN_WADIAH", "setoran-1", "TAB-setoran-1",
                        new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(100)), new PostingAmount("CASH", "002", Money.of(100))),
                deposit("TABUNGAN_WADIAH", "setoran-1", "TAB-setoran-1",
                        new PostingAmount("CASH", "002", Money.of(60)), new PostingAmount("CASH", "002", Money.of(40)),
                        new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(100))))) {
            assertThatThrownBy(() -> post(TELLER_A, different))
                    .isInstanceOf(PostingRejectedException.class)
                    .hasMessageContaining("idempotency key");
        }

        assertThat(journals(TENANT_A)).hasSize(1);
        assertThat(lines(TENANT_A, 1).getValues("amount", BigDecimal.class))
                .containsExactly(new BigDecimal("100.00"), new BigDecimal("100.00"));
    }

    @Test
    void retryingAJournalWithRakLinesReturnsIt() {
        long first = post(TELLER_A, wadiahDeposit("setoran-1", "002", "001", "100"));

        assertThat(post(TELLER_A, wadiahDeposit("setoran-1", "002", "001", "100.00"))).isEqualTo(first);
        assertThat(journals(TENANT_A)).hasSize(1);
        assertThat(counter(TENANT_A)).isEqualTo(1);
    }

    /**
     * Review of #23: a caller may post RAK itself (the teller's inter-branch cash movements, ADR 0013), so a
     * caller's RAK line must not be mistaken for one the ledger added when a key is reused.
     */
    @Test
    void reusingAKeyWithoutTheCallersOwnRakLineIsRejected() {
        var interBranch = new TransactionType("UJI_KAS_ANTAR_KANTOR");
        owner.execute("insert into journal_template (tenant_id, transaction_type, product, version, effective_from)"
                + " values (?, 'UJI_KAS_ANTAR_KANTOR', 'KAS', 1, date '2020-01-01')", TENANT_A);
        owner.execute("insert into journal_template_line (tenant_id, transaction_type, product, version, role, side, gl_account_code)"
                + " values (?, 'UJI_KAS_ANTAR_KANTOR', 'KAS', 1, 'CASH', 'DEBIT', ?),"
                + " (?, 'UJI_KAS_ANTAR_KANTOR', 'KAS', 1, 'RAK', 'CREDIT', ?)", TENANT_A, KAS_TELLER, TENANT_A, RAK);
        post(TELLER_A, new Posting(interBranch, "KAS", "kirim-1", "KAS-1", List.of(
                new PostingAmount("CASH", "002", Money.of(100)), new PostingAmount("RAK", "002", Money.of(100)))));

        assertThatThrownBy(() -> post(TELLER_A, new Posting(interBranch, "KAS", "kirim-1", "KAS-1", List.of(
                        new PostingAmount("CASH", "002", Money.of(100))))))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("idempotency key");
        assertThat(post(TELLER_A, new Posting(interBranch, "KAS", "kirim-1", "KAS-1", List.of(
                new PostingAmount("CASH", "002", Money.of(100)), new PostingAmount("RAK", "002", Money.of(100))))))
                .isEqualTo(1);
        assertThat(journals(TENANT_A)).hasSize(1);
    }

    @Test
    void aRejectedPostingRollsBackTheCallersTransactionEvenWhenTheCallerCatchesIt() {
        post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"));

        var rejected = List.<Posting>of(
                deposit("TABUNGAN_WADIAH", "k2", "r2", new PostingAmount("CASH", "002", Money.of("100.00")),
                        new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of("100.01"))),
                deposit("DEPOSITO_MUDHARABAH", "k3", "r3", new PostingAmount("CASH", "002", Money.of(1)),
                        new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(1))),
                wadiahDeposit("k4", "009", "002", "100"),
                wadiahDeposit("k1", "002", "002", "999"),
                wadiahDeposit("k6", "002", "002", "0"));
        for (var posting : rejected) {
            var caught = new java.util.concurrent.atomic.AtomicReference<RuntimeException>();
            // The caller swallows the rejection and tries to commit.
            assertThatThrownBy(() -> runAs(TELLER_A, () -> tx.executeWithoutResult(s -> {
                        // The caller's own change, made before it posts: it must not survive the rejection.
                        dsl.execute("insert into branch (code, name) values ('099', 'Perubahan Pemanggil')");
                        try {
                            ledger.post(posting);
                        } catch (PostingRejectedException e) { // UnbalancedJournalException included
                            caught.set(e);
                        }
                    })))
                    .as(posting.idempotencyKey())
                    .isInstanceOf(UnexpectedRollbackException.class);
            assertThat(caught.get()).as(posting.idempotencyKey()).isNotNull();
            assertThat(owner.fetchCount(org.jooq.impl.DSL.table("branch"), org.jooq.impl.DSL.field("code").eq("099")))
                    .as("the caller's change after %s", posting.idempotencyKey()).isZero();
        }

        assertThat(journals(TENANT_A)).hasSize(1);
        assertThat(owner.fetchCount(org.jooq.impl.DSL.table("journal_line"))).isEqualTo(2);
        assertThat(counter(TENANT_A)).isEqualTo(1);
        assertThat(post(TELLER_A, wadiahDeposit("k5", "002", "002", "100"))).isEqualTo(2);
    }

    // AC5: what a journal carries; append-only

    @Test
    void aJournalCarriesTheBusinessDateWallClockTimeTemplateVersionReferenceAndStaffMember() {
        Instant before = Instant.now().truncatedTo(ChronoUnit.MICROS);
        post(TELLER_A, deposit("TABUNGAN_WADIAH", "k1", "TABUNGAN/0001/SETOR",
                new PostingAmount("CASH", "002", Money.of(100)), new PostingAmount("CUSTOMER_ACCOUNT", "001", Money.of(100))));
        Instant after = Instant.now();

        var journal = journals(TENANT_A).get(0);
        assertThat(journal.get("number", Long.class)).isEqualTo(1);
        assertThat(journal.get("business_date", LocalDate.class)).isEqualTo(BUSINESS_DATE);
        assertThat(journal.get("posted_at", OffsetDateTime.class).toInstant()).isBetween(before, after);
        assertThat(journal.get("transaction_type", String.class)).isEqualTo("TABUNGAN_CASH_DEPOSIT");
        assertThat(journal.get("product", String.class)).isEqualTo("TABUNGAN_WADIAH");
        assertThat(journal.get("template_version", Integer.class)).isEqualTo(1);
        assertThat(journal.get("idempotency_key", String.class)).isEqualTo("k1");
        assertThat(journal.get("reference", String.class)).isEqualTo("TABUNGAN/0001/SETOR");
        assertThat(journal.get("posted_by", String.class)).isEqualTo("ujla.teller");
        assertThat(journal.get("posted_by_kind", String.class)).isEqualTo("STAFF");
        assertThat(journal.get("line_count", Integer.class)).isEqualTo(4);
    }

    @Test
    void theApplicationRoleCannotUpdateOrDeleteJournalsOrTheirLines() {
        for (var table : List.of("journal", "journal_line")) {
            var privileges = owner.fetchSingle("""
                    select has_table_privilege(?, ?, 'SELECT'), has_table_privilege(?, ?, 'INSERT'),
                           has_table_privilege(?, ?, 'UPDATE'), has_table_privilege(?, ?, 'DELETE'),
                           has_table_privilege(?, ?, 'TRUNCATE'), has_any_column_privilege(?, ?, 'UPDATE')""",
                    TestDatabase.APP_ROLE, table, TestDatabase.APP_ROLE, table, TestDatabase.APP_ROLE, table,
                    TestDatabase.APP_ROLE, table, TestDatabase.APP_ROLE, table, TestDatabase.APP_ROLE, table);
            assertThat(privileges.intoList()).as(table).containsExactly(true, true, false, false, false, false);
        }
        post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"));

        for (var sql : List.of("update journal set reference = 'DIUBAH'", "delete from journal",
                "update journal_line set amount = 1", "delete from journal_line")) {
            assertThatThrownBy(() -> runAs(TELLER_A, () -> tx.executeWithoutResult(s -> dsl.execute(sql))))
                    .as(sql)
                    .isInstanceOf(DataAccessException.class)
                    .rootCause().hasMessageContaining("permission denied");
        }
        assertThat(journals(TENANT_A).getValues("reference", String.class)).containsExactly("TAB-k1");
        assertThat(lines(TENANT_A, 1).getValues("amount", BigDecimal.class))
                .containsExactly(new BigDecimal("100.00"), new BigDecimal("100.00"));
    }

    @Test
    void evenTheOwnerCannotUpdateOrDeleteJournalsOrTheirLines() {
        post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"));

        for (var table : List.of("journal", "journal_line")) {
            assertThatThrownBy(() -> owner.execute("delete from " + table)).hasMessageContaining(table + " is append-only");
        }
        assertThatThrownBy(() -> owner.execute("update journal set reference = 'DIUBAH'")).hasMessageContaining("append-only");
        assertThatThrownBy(() -> owner.execute("update journal_line set amount = 1")).hasMessageContaining("append-only");
        assertThat(journals(TENANT_A)).hasSize(1);
    }

    @Test
    void theApplicationRoleMayOnlyReadTheChartOfAccountsAndTemplates() {
        for (var table : List.of("gl_account", "journal_template", "journal_template_line")) {
            var privileges = owner.fetchSingle("""
                    select has_table_privilege(?, ?, 'SELECT'), has_table_privilege(?, ?, 'INSERT'),
                           has_table_privilege(?, ?, 'UPDATE'), has_table_privilege(?, ?, 'DELETE'),
                           has_table_privilege(?, ?, 'TRUNCATE'), has_any_column_privilege(?, ?, 'INSERT, UPDATE')""",
                    TestDatabase.APP_ROLE, table, TestDatabase.APP_ROLE, table, TestDatabase.APP_ROLE, table,
                    TestDatabase.APP_ROLE, table, TestDatabase.APP_ROLE, table, TestDatabase.APP_ROLE, table);
            assertThat(privileges.intoList()).as(table).containsExactly(true, false, false, false, false, false);
        }
    }

    /** Without its counter row, a tenant's numbers would start again at 1. */
    @Test
    void theApplicationRoleCannotDeleteTheJournalCounter() {
        var privileges = owner.fetchSingle("""
                select has_table_privilege(?, 'journal_counter', 'SELECT'), has_table_privilege(?, 'journal_counter', 'INSERT'),
                       has_table_privilege(?, 'journal_counter', 'UPDATE'), has_table_privilege(?, 'journal_counter', 'DELETE'),
                       has_table_privilege(?, 'journal_counter', 'TRUNCATE')""",
                TestDatabase.APP_ROLE, TestDatabase.APP_ROLE, TestDatabase.APP_ROLE, TestDatabase.APP_ROLE, TestDatabase.APP_ROLE);
        assertThat(privileges.intoList()).containsExactly(true, true, true, false, false);
    }

    // AC6: a journal must balance, in code and in the database

    @Test
    void anUnbalancedJournalIsRejectedAndNothingIsPosted() {
        post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"));

        assertThatThrownBy(() -> post(TELLER_A, deposit("TABUNGAN_WADIAH", "k2", "r2",
                        new PostingAmount("CASH", "002", Money.of("100.00")),
                        new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of("100.01")))))
                .isInstanceOf(UnbalancedJournalException.class);

        assertThat(journals(TENANT_A)).hasSize(1);
        assertThat(owner.fetchCount(org.jooq.impl.DSL.table("journal_line"))).isEqualTo(2);
        assertThat(counter(TENANT_A)).isEqualTo(1);
        assertThat(post(TELLER_A, wadiahDeposit("k3", "002", "002", "100"))).isEqualTo(2);
    }

    void insertJournalAsApp(StaffUser staff, long number, int lineCount, String linesSql) {
        runAs(staff, () -> tx.executeWithoutResult(s -> {
            dsl.execute("insert into journal (number, business_date, posted_at, transaction_type, product, template_version,"
                    + " idempotency_key, reference, posted_by, line_count) values (?, date '2020-01-02', now(),"
                    + " 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, ?, 'langsung', 'ujla.teller', ?)",
                    number, "langsung-" + number, lineCount);
            if (linesSql != null) {
                dsl.execute("insert into journal_line (journal_number, line_number, role, gl_account_code, branch_code, side, amount)"
                        + " values " + linesSql.replace(":n", String.valueOf(number)));
            }
        }));
    }

    @Test
    void theDatabaseRejectsAJournalThatDoesNotBalance() {
        assertThatThrownBy(() -> insertJournalAsApp(TELLER_A, 1, 2,
                        "(:n, 1, 'CASH', '101.02', '002', 'DEBIT', 100), (:n, 2, 'CUSTOMER_ACCOUNT', '210.01', '002', 'CREDIT', 99.99)"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("does not balance");

        assertThat(journals(TENANT_A)).isEmpty();
    }

    /** Postgres looks for a table among temporary ones first, unless the function fixes its search path. */
    @Test
    void temporaryTablesCannotHideAnUnbalancedJournalFromTheDatabasesCheck() {
        assertThatThrownBy(() -> runAs(TELLER_A, () -> tx.executeWithoutResult(s -> {
            dsl.execute("create temporary table journal (like public.journal) on commit drop");
            dsl.execute("create temporary table journal_line (like public.journal_line) on commit drop");
            dsl.execute("insert into public.journal (number, business_date, posted_at, transaction_type, product, template_version,"
                    + " idempotency_key, reference, posted_by, line_count) values (1, date '2020-01-02', now(),"
                    + " 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, 'bayangan', 'langsung', 'ujla.teller', 2)");
            dsl.execute("insert into public.journal_line (journal_number, line_number, role, gl_account_code, branch_code, side, amount)"
                    + " values (1, 1, 'CASH', '101.02', '002', 'DEBIT', 100), (1, 2, 'CUSTOMER_ACCOUNT', '210.01', '002', 'CREDIT', 1)");
        }))).isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("does not balance");

        assertThat(journals(TENANT_A)).isEmpty();
    }

    @Test
    void temporaryTablesCannotHideAJournalWithoutLinesFromTheCheckAtCommit() {
        assertThatThrownBy(() -> runAs(TELLER_A, () -> tx.executeWithoutResult(s -> {
            dsl.execute("create temporary table journal_line on commit drop as"
                    + " select ?::varchar as tenant_id, 1::bigint as journal_number from generate_series(1, 2)", TENANT_A);
            dsl.execute("insert into public.journal (number, business_date, posted_at, transaction_type, product, template_version,"
                    + " idempotency_key, reference, posted_by, line_count) values (1, date '2020-01-02', now(),"
                    + " 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, 'bayangan', 'langsung', 'ujla.teller', 2)");
        }))).isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("exactly its 2 lines, not 0");

        assertThat(journals(TENANT_A)).isEmpty();
    }

    @Test
    void theDatabaseRejectsAJournalThatDoesNotBalanceWithinEachBranch() {
        assertThatThrownBy(() -> insertJournalAsApp(TELLER_A, 1, 2,
                        "(:n, 1, 'CASH', '101.02', '002', 'DEBIT', 100), (:n, 2, 'CUSTOMER_ACCOUNT', '210.01', '001', 'CREDIT', 100)"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("does not balance in branch");

        assertThat(journals(TENANT_A)).isEmpty();
    }

    @Test
    void theDatabaseRejectsAJournalWithoutItsLines() {
        // Checked when the transaction commits, so the commit fails.
        assertThatThrownBy(() -> insertJournalAsApp(TELLER_A, 1, 2, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("commit")
                .rootCause().hasMessageContaining("journal 1 must have exactly its 2 lines, not 0");
        assertThatThrownBy(() -> insertJournalAsApp(TELLER_A, 1, 3,
                        "(:n, 1, 'CASH', '101.02', '002', 'DEBIT', 100), (:n, 2, 'CUSTOMER_ACCOUNT', '210.01', '002', 'CREDIT', 100)"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("journal 1 must have exactly its 3 lines, not 2");

        assertThat(journals(TENANT_A)).isEmpty();
    }

    @Test
    void theDatabaseRejectsLinesAddedToAJournalAlreadyPosted() {
        post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"));

        assertThatThrownBy(() -> runAs(TELLER_A, () -> tx.executeWithoutResult(s -> dsl.execute(
                        "insert into journal_line (journal_number, line_number, role, gl_account_code, branch_code, side, amount)"
                                + " values (1, 3, 'CASH', '101.02', '002', 'DEBIT', 5), (1, 4, 'CUSTOMER_ACCOUNT', '210.01', '002', 'CREDIT', 5)"))))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("journal 1 must have exactly its 2 lines, not 4");

        assertThat(lines(TENANT_A, 1)).hasSize(2);
    }

    @Test
    void theDatabaseRejectsZeroAndNegativeAmounts() {
        for (var amount : List.of("0", "-100")) {
            assertThatThrownBy(() -> insertJournalAsApp(TELLER_A, 1, 2,
                            "(:n, 1, 'CASH', '101.02', '002', 'DEBIT', " + amount + "),"
                                    + " (:n, 2, 'CUSTOMER_ACCOUNT', '210.01', '002', 'CREDIT', " + amount + ")"))
                    .isInstanceOf(DataAccessException.class)
                    .rootCause().hasMessageContaining("journal_line_amount_check");
        }

        assertThat(journals(TENANT_A)).isEmpty();
    }

    @Test
    void theDatabaseAcceptsABalancedJournal() {
        insertJournalAsApp(TELLER_A, 7, 2,
                "(:n, 1, 'CASH', '101.02', '002', 'DEBIT', 100), (:n, 2, 'CUSTOMER_ACCOUNT', '210.01', '002', 'CREDIT', 100)");

        assertThat(journals(TENANT_A).getValues("number", Long.class)).containsExactly(7L);
    }

    @Test
    void amountsAreNumeric19Comma2() {
        var amount = owner.fetchSingle("select numeric_precision, numeric_scale from information_schema.columns"
                + " where table_name = 'journal_line' and column_name = 'amount'");
        assertThat(amount.intoList()).containsExactly(19, 2);
    }

    // AC7: RAK

    @Test
    void aJournalAcrossBranchesGetsRakLinesSoEachBranchBalances() {
        // A customer of branch 001 deposits cash at branch 002 (ADR 0013).
        long number = post(TELLER_A, wadiahDeposit("k1", "002", "001", "250000"));

        assertThat(lines(TENANT_A, number)).extracting(
                        r -> r.get("role"), r -> r.get("gl_account_code"), r -> r.get("branch_code"), r -> r.get("side"),
                        r -> r.get("amount", BigDecimal.class), r -> r.get("added_by_ledger"))
                .containsExactly(
                        tuple("CASH", KAS_TELLER, "002", "DEBIT", new BigDecimal("250000.00"), false),
                        tuple("CUSTOMER_ACCOUNT", TABUNGAN_WADIAH, "001", "CREDIT", new BigDecimal("250000.00"), false),
                        tuple("RAK", RAK, "001", "DEBIT", new BigDecimal("250000.00"), true),
                        tuple("RAK", RAK, "002", "CREDIT", new BigDecimal("250000.00"), true));
    }

    @Test
    void theRakAccountComesFromTheChartOfAccounts() {
        owner.execute("update gl_account set purpose = null where tenant_id = ? and purpose = 'RAK'", TENANT_A);
        owner.execute("update gl_account set purpose = 'RAK' where tenant_id = ? and code = '101.01'", TENANT_A);

        long number = post(TELLER_A, wadiahDeposit("k1", "002", "001", "10"));

        assertThat(lines(TENANT_A, number)).filteredOn(r -> r.get("role").equals("RAK"))
                .extracting(r -> r.get("gl_account_code")).containsExactly("101.01", "101.01");
    }

    // AC8: gapless numbers

    @Test
    void aRolledBackPostingDoesNotUseUpANumber() {
        post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"));
        long rolledBack = callAs(TELLER_A, () -> tx.execute(s -> {
            long n = ledger.post(wadiahDeposit("k2", "002", "002", "100")).number();
            s.setRollbackOnly();
            return n;
        }));
        long next = post(TELLER_A, wadiahDeposit("k3", "002", "002", "100"));

        assertThat(rolledBack).isEqualTo(2);
        assertThat(next).isEqualTo(2);
        assertThat(journals(TENANT_A).getValues("number", Long.class)).containsExactly(1L, 2L);
        assertThat(journals(TENANT_A).getValues("idempotency_key", String.class)).containsExactly("k1", "k3");
    }

    @Test
    void eachTenantNumbersItsOwnJournals() {
        assertThat(post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"))).isEqualTo(1);
        assertThat(post(TELLER_A, wadiahDeposit("k2", "002", "002", "100"))).isEqualTo(2);
        assertThat(post(TELLER_B, wadiahDeposit("k3", "002", "002", "100"))).isEqualTo(1);

        assertThat(counter(TENANT_A)).isEqualTo(2);
        assertThat(counter(TENANT_B)).isEqualTo(1);
    }

    // AC1 and AC11: tenant tables, and tenant B against tenant A's ledger

    @Test
    void everyLedgerTableHasATenantAndForcesRowLevelSecurity() {
        for (var table : List.of("gl_account", "journal_template", "journal_template_line", "journal_counter", "journal", "journal_line")) {
            var flags = owner.fetchSingle("""
                    select c.relrowsecurity, c.relforcerowsecurity,
                           exists (select from pg_attribute a where a.attrelid = c.oid and a.attname = 'tenant_id'
                                   and a.attnotnull and not a.attisdropped),
                           (select array_agg(p.polname) from pg_policy p where p.polrelid = c.oid)
                    from pg_class c where c.oid = ('public.' || ?)::regclass""", table);
            assertThat(flags.get(0, Boolean.class)).as("%s RLS", table).isTrue();
            assertThat(flags.get(1, Boolean.class)).as("%s forced RLS", table).isTrue();
            assertThat(flags.get(2, Boolean.class)).as("%s tenant_id", table).isTrue();
            assertThat(flags.get(3, String[].class)).as("%s policies", table).containsExactly("tenant_isolation");
        }
    }

    @Test
    void everyLedgerForeignKeyIncludesTheTenantSoNoRowCanReferenceAnotherTenantsRow() {
        var foreignKeys = owner.fetch("""
                select c.conname, c.conrelid::regclass::text as from_table,
                       (select a.attname from pg_attribute a where a.attrelid = c.conrelid and a.attnum = c.conkey[1]) as first_column,
                       (select a.attname from pg_attribute a where a.attrelid = c.confrelid and a.attnum = c.confkey[1]) as first_referenced
                from pg_constraint c
                where c.contype = 'f' and c.conrelid::regclass::text in
                      ('journal_template', 'journal_template_line', 'journal', 'journal_line')""");

        assertThat(foreignKeys.getValues("conname", String.class)).containsExactlyInAnyOrder(
                "journal_template_line_template_fkey", "journal_template_line_gl_account_fkey",
                "journal_template_fkey", "journal_line_journal_fkey", "journal_line_gl_account_fkey",
                "journal_reverses_fkey");
        assertThat(foreignKeys).allSatisfy(fk -> {
            assertThat(fk.get("first_column", String.class)).as("%s", fk.get("conname")).isEqualTo("tenant_id");
            assertThat(fk.get("first_referenced", String.class)).as("%s", fk.get("conname")).isEqualTo("tenant_id");
        });
    }

    @Test
    void tenantBCannotReadTenantAsLedger() {
        post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"));

        for (var table : List.of("journal", "journal_line", "journal_counter")) {
            int visible = callAs(TELLER_B, () -> tx.execute(s -> dsl.fetchCount(org.jooq.impl.DSL.table(table))));
            assertThat(visible).as(table).isZero();
        }
        int ownAccounts = callAs(TELLER_B, () -> tx.execute(s -> dsl.fetchCount(org.jooq.impl.DSL.table("gl_account"))));
        assertThat(ownAccounts).isEqualTo(owner.fetchCount(org.jooq.impl.DSL.table("gl_account"),
                org.jooq.impl.DSL.field("tenant_id").eq(TENANT_B)));
    }

    @Test
    void tenantBCannotPostWithTenantAsTemplates() {
        owner.execute("delete from journal_template_line where tenant_id = ?", TENANT_B);
        owner.execute("delete from journal_template where tenant_id = ?", TENANT_B);

        assertThatThrownBy(() -> post(TELLER_B, wadiahDeposit("k1", "002", "002", "100")))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("No journal template");
        // Nor by writing a journal that points at tenant A's template version directly.
        assertThatThrownBy(() -> insertJournalAsApp(TELLER_B, 1, 2,
                        "(:n, 1, 'CASH', '101.02', '002', 'DEBIT', 100), (:n, 2, 'CUSTOMER_ACCOUNT', '210.01', '002', 'CREDIT', 100)"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("journal_template_fkey");

        assertThat(owner.fetchCount(org.jooq.impl.DSL.table("journal"))).isZero();
    }

    @Test
    void tenantBCannotReuseTenantAsIdempotencyKeys() {
        long a = post(TELLER_A, wadiahDeposit("setoran-1", "002", "002", "100"));
        long b = post(TELLER_B, wadiahDeposit("setoran-1", "002", "002", "999"));

        assertThat(a).isEqualTo(1);
        assertThat(b).isEqualTo(1);
        assertThat(journals(TENANT_A).getValues("idempotency_key", String.class)).containsExactly("setoran-1");
        assertThat(journals(TENANT_B).getValues("idempotency_key", String.class)).containsExactly("setoran-1");
        assertThat(lines(TENANT_A, 1).getValues("amount", BigDecimal.class)).containsOnly(new BigDecimal("100.00"));
        assertThat(lines(TENANT_B, 1).getValues("amount", BigDecimal.class)).containsOnly(new BigDecimal("999.00"));
        assertThat(journals(TENANT_B).get(0).get("business_date", LocalDate.class)).isEqualTo(BUSINESS_DATE_B);
    }

    @Test
    void tenantBCannotWriteIntoTenantAsJournals() {
        post(TELLER_A, wadiahDeposit("k1", "002", "002", "100"));

        // Lines for journal 1 under tenant B belong to B, which has no journal 1.
        assertThatThrownBy(() -> runAs(TELLER_B, () -> tx.executeWithoutResult(s -> dsl.execute(
                        "insert into journal_line (journal_number, line_number, role, gl_account_code, branch_code, side, amount)"
                                + " values (1, 3, 'CASH', '101.02', '002', 'DEBIT', 5), (1, 4, 'CUSTOMER_ACCOUNT', '210.01', '002', 'CREDIT', 5)"))))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("journal_line_journal_fkey");
        // Naming tenant A outright is refused by row-level security.
        for (var sql : List.of(
                "insert into journal (tenant_id, number, business_date, posted_at, transaction_type, product, template_version,"
                        + " idempotency_key, reference, posted_by, line_count) values ('" + TENANT_A + "', 2, date '2020-01-02', now(),"
                        + " 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, 'asing', 'asing', 'ujlb.teller', 2)",
                "insert into journal_line (tenant_id, journal_number, line_number, role, gl_account_code, branch_code, side, amount)"
                        + " values ('" + TENANT_A + "', 1, 3, 'CASH', '101.02', '002', 'DEBIT', 5),"
                        + " ('" + TENANT_A + "', 1, 4, 'CUSTOMER_ACCOUNT', '210.01', '002', 'CREDIT', 5)")) {
            assertThatThrownBy(() -> runAs(TELLER_B, () -> tx.executeWithoutResult(s -> dsl.execute(sql))))
                    .as(sql)
                    .isInstanceOf(DataAccessException.class)
                    .rootCause().hasMessageContaining("row-level security");
        }
        assertThatThrownBy(() -> runAs(TELLER_B, () -> tx.executeWithoutResult(s -> dsl.execute(
                        "insert into journal_counter (tenant_id, last_number) values (?, 0)", TENANT_A))))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");
        int counterUpdated = callAs(TELLER_B, () -> tx.execute(s -> dsl.execute("update journal_counter set last_number = 0")));

        assertThat(counterUpdated).isZero();
        assertThat(counter(TENANT_A)).isEqualTo(1);
        assertThat(lines(TENANT_A, 1)).hasSize(2);
    }
}
