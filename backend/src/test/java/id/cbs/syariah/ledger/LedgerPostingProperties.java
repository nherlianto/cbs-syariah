package id.cbs.syariah.ledger;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.CbsSyariahApplication;
import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Assume;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.lifecycle.AfterContainer;
import net.jqwik.api.lifecycle.BeforeContainer;
import net.jqwik.api.lifecycle.BeforeTry;
import org.jooq.DSLContext;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ledger invariants as jqwik properties against real Postgres (issue #19, AC10). jqwik does not run
 * Spring's JUnit extension, so the application is started once for the class, against the shared
 * test database. Postings use the synthetic templates (synthetic, not for production).
 */
class LedgerPostingProperties {

    static final String TENANT = "ujlp";
    static final List<String> BRANCHES = List.of("001", "002", "003");
    static final StaffUser TELLER = staff(TENANT, "ujlp.teller", "002", StaffRole.TELLER);

    static ConfigurableApplicationContext context;
    static Ledger ledger;
    static TransactionTemplate tx;
    static DSLContext owner;

    @BeforeContainer
    static void start() {
        var args = new ArrayList<String>();
        TestDatabase.SHARED.register((name, value) -> args.add("--" + name + "=" + value.get()));
        args.add("--server.port=0");
        context = new SpringApplicationBuilder(CbsSyariahApplication.class).run(args.toArray(String[]::new));
        ledger = context.getBean(Ledger.class);
        tx = context.getBean(TransactionTemplate.class);
        owner = TestDatabase.SHARED.owner();
    }

    @AfterContainer
    static void stop() {
        LedgerTestData.reset(TENANT);
        if (context != null) {
            context.close();
        }
    }

    @BeforeTry
    void freshTenant() {
        LedgerTestData.reset(TENANT);
        LedgerTestData.tenant(TENANT, LocalDate.of(2020, 1, 2));
    }

    static Posting deposit(String key, List<PostingAmount> amounts) {
        return new Posting(TransactionType.TABUNGAN_CASH_DEPOSIT, "TABUNGAN_WADIAH", key, "REF-" + key, amounts);
    }

    long post(Posting posting) {
        return callAs(TELLER, () -> tx.execute(s -> ledger.post(posting)));
    }

    record Line(String branch, String side, BigDecimal amount) {
        BigDecimal signed() {
            return side.equals("DEBIT") ? amount : amount.negate();
        }
    }

    List<Line> savedLines(long number) {
        return owner.fetch("select branch_code, side, amount from journal_line where tenant_id = ? and journal_number = ?",
                        TENANT, number)
                .map(r -> new Line(r.get(0, String.class), r.get(1, String.class), r.get(2, BigDecimal.class)));
    }

    List<Long> savedNumbers() {
        return owner.fetch("select number from journal where tenant_id = ? order by number", TENANT).getValues(0, Long.class);
    }

    long rowCount(String table) {
        return owner.fetchSingle("select count(*) from " + table + " where tenant_id = ?", TENANT).get(0, Long.class);
    }

    long counter() {
        return owner.fetchSingle("select last_number from journal_counter where tenant_id = ?", TENANT).get(0, Long.class);
    }

    @Property(tries = 40)
    void anyAcceptedJournalBalancesOverallAndWithinEachBranch(@ForAll("balancedDeposits") List<PostingAmount> amounts) {
        long number = post(deposit("k", amounts));

        var lines = savedLines(number);
        assertThat(lines).hasSizeGreaterThanOrEqualTo(amounts.size());
        assertThat(lines.stream().map(Line::signed).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("0");
        for (var branch : BRANCHES) {
            assertThat(lines.stream().filter(l -> l.branch().equals(branch)).map(Line::signed).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .as("branch %s", branch)
                    .isEqualByComparingTo("0");
        }
    }

    @Property(tries = 40)
    void anyUnbalancedJournalIsRejectedAndLeavesNoTrace(
            @ForAll("cash") List<PostingAmount> cash, @ForAll("customerAccounts") List<PostingAmount> customerAccounts) {
        Assume.that(total(cash).compareTo(total(customerAccounts)) != 0);
        long before = post(deposit("sebelum", List.of(
                new PostingAmount("CASH", "001", Money.of(1)), new PostingAmount("CUSTOMER_ACCOUNT", "001", Money.of(1)))));
        var amounts = new ArrayList<>(cash);
        amounts.addAll(customerAccounts);

        assertThatThrownBy(() -> post(deposit("tidak-seimbang", amounts))).isInstanceOf(UnbalancedJournalException.class);

        assertThat(savedNumbers()).containsExactly(before);
        assertThat(rowCount("journal_line")).isEqualTo(2);
        assertThat(counter()).isEqualTo(before);
        assertThat(post(deposit("sesudah", List.of(
                new PostingAmount("CASH", "001", Money.of(1)), new PostingAmount("CUSTOMER_ACCOUNT", "001", Money.of(1))))))
                .isEqualTo(before + 1);
    }

    enum Outcome { COMMIT, ROLLBACK, REJECTED }

    @Property(tries = 15)
    void numbersStayGaplessAcrossConcurrentAndRolledBackPostings(@ForAll("outcomes") List<Outcome> outcomes) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(outcomes.size());
        try {
            var start = new CountDownLatch(1);
            var results = new ArrayList<Future<Long>>();
            for (int i = 0; i < outcomes.size(); i++) {
                var outcome = outcomes.get(i);
                var key = "k" + i;
                results.add(pool.submit(() -> {
                    start.await();
                    return postWithOutcome(key, outcome);
                }));
            }
            start.countDown();
            var committedNumbers = new ArrayList<Long>();
            for (int i = 0; i < outcomes.size(); i++) {
                Long number = results.get(i).get(60, TimeUnit.SECONDS);
                if (outcomes.get(i) == Outcome.COMMIT) {
                    committedNumbers.add(number);
                }
            }

            long committed = outcomes.stream().filter(o -> o == Outcome.COMMIT).count();
            var expected = LongStream.rangeClosed(1, committed).boxed().toList();
            assertThat(savedNumbers()).containsExactlyElementsOf(expected);
            assertThat(committedNumbers).containsExactlyInAnyOrderElementsOf(expected);
            if (committed > 0) {
                assertThat(counter()).isEqualTo(committed);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** The number posted, or null when the posting was rejected. */
    Long postWithOutcome(String key, Outcome outcome) {
        return callAs(TELLER, () -> {
            try {
                return tx.execute(s -> {
                    var cash = Money.of(outcome == Outcome.REJECTED ? 101 : 100);
                    long number = ledger.post(deposit(key, List.of(
                            new PostingAmount("CASH", "002", cash), new PostingAmount("CUSTOMER_ACCOUNT", "001", Money.of(100)))));
                    if (outcome == Outcome.ROLLBACK) {
                        s.setRollbackOnly();
                    }
                    return number;
                });
            } catch (UnbalancedJournalException e) {
                return null;
            }
        });
    }

    static BigDecimal total(List<PostingAmount> amounts) {
        return amounts.stream().map(a -> a.amount().amount()).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static Arbitrary<PostingAmount> amount(String role) {
        var money = Arbitraries.longs().between(1, 1_000_000_000_000L).map(sen -> new Money(BigDecimal.valueOf(sen, 2)));
        return net.jqwik.api.Combinators.combine(Arbitraries.of(BRANCHES), money)
                .as((branch, m) -> new PostingAmount(role, branch, m));
    }

    @Provide
    Arbitrary<List<PostingAmount>> cash() {
        return amount("CASH").list().ofMinSize(1).ofMaxSize(4);
    }

    @Provide
    Arbitrary<List<PostingAmount>> customerAccounts() {
        return amount("CUSTOMER_ACCOUNT").list().ofMinSize(1).ofMaxSize(4);
    }

    @Provide
    Arbitrary<List<PostingAmount>> balancedDeposits() {
        return Balanced.amounts(List.of("CASH"), List.of("CUSTOMER_ACCOUNT"), BRANCHES);
    }

    @Provide
    Arbitrary<List<Outcome>> outcomes() {
        return Arbitraries.of(Outcome.class).list().ofMinSize(1).ofMaxSize(12);
    }
}
