package id.cbs.syariah.ledger;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;

import id.cbs.syariah.CbsSyariahApplication;
import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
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
 * Issue #21, R22: over any days of any postings, each day's snapshot equals the sum of every journal
 * line up to that day, and balances. The sum is kept here, from the amounts posted.
 */
class SnapshotProperties {

    static final String TENANT = "ujls";
    static final StaffUser TELLER = staff(TENANT, "ujls.teller", "002", StaffRole.TELLER);

    static ConfigurableApplicationContext context;
    static Ledger ledger;
    static DayClosing dayClosing;
    static ClosingDay closingDay;
    static GlBalances balances;
    static TransactionTemplate tx;
    static DSLContext owner;

    @BeforeContainer
    static void start() {
        var args = new ArrayList<String>();
        TestDatabase.SHARED.register((name, value) -> args.add("--" + name + "=" + value.get()));
        args.add("--server.port=0");
        context = new SpringApplicationBuilder(CbsSyariahApplication.class).run(args.toArray(String[]::new));
        ledger = context.getBean(Ledger.class);
        dayClosing = context.getBean(DayClosing.class);
        closingDay = context.getBean(ClosingDay.class);
        balances = context.getBean(GlBalances.class);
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
        LedgerTestData.tenant(TENANT, LocalDate.of(2020, 1, 1));
    }

    record Movement(boolean deposit, String cashBranch, String accountBranch, BigDecimal amount) {}

    /** One day: its postings, whether a failed run wrote a snapshot half way, and the days until the next date. */
    record Day(List<Movement> movements, boolean snapshotHalfWay, int daysToNext) {}

    @Provide
    Arbitrary<List<Day>> days() {
        var branch = Arbitraries.of("001", "002", "003");
        var amount = Arbitraries.bigDecimals().between(new BigDecimal("0.01"), new BigDecimal("999999999.99")).ofScale(2);
        var movement = Combinators.combine(Arbitraries.of(true, false), branch, branch, amount).as(Movement::new);
        return Combinators.combine(movement.list().ofMaxSize(5), Arbitraries.of(true, false), Arbitraries.integers().between(1, 14))
                .as(Day::new).list().ofMinSize(1).ofMaxSize(4);
    }

    @Property(tries = 25)
    void eachSnapshotIsTheSumOfEveryLineUpToItsDate(@ForAll("days") List<Day> days) {
        var expected = new HashMap<String, BigDecimal>();
        var date = LocalDate.of(2020, 1, 1);
        int key = 0;
        for (var day : days) {
            for (int i = 0; i < day.movements().size(); i++) {
                post("k" + key++, day.movements().get(i), expected);
                if (i == 0 && day.snapshotHalfWay()) {
                    writeSnapshot();
                }
                assertThat(current()).isEqualTo(expected);
            }
            writeSnapshot();
            assertThat(snapshot(date)).isEqualTo(expected);
            assertThat(snapshot(date).values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("0");
            var next = date.plusDays(day.daysToNext());
            inTransaction(() -> closingDay.advance(next));
            date = next;
        }
    }

    void post(String key, Movement m, Map<String, BigDecimal> expected) {
        var type = m.deposit() ? TransactionType.TABUNGAN_CASH_DEPOSIT : TransactionType.TABUNGAN_CASH_WITHDRAWAL;
        inTransaction(() -> ledger.post(new Posting(type, "TABUNGAN_WADIAH", key, key,
                List.of(new PostingAmount("CASH", m.cashBranch(), new Money(m.amount())),
                        new PostingAmount("CUSTOMER_ACCOUNT", m.accountBranch(), new Money(m.amount()))))));
        var signed = m.deposit() ? m.amount() : m.amount().negate();
        expected.merge("101.02 " + m.cashBranch(), signed, BigDecimal::add);
        expected.merge("210.01 " + m.accountBranch(), signed.negate(), BigDecimal::add);
        if (!m.cashBranch().equals(m.accountBranch())) {
            expected.merge("190.01 " + m.cashBranch(), signed.negate(), BigDecimal::add);
            expected.merge("190.01 " + m.accountBranch(), signed, BigDecimal::add);
        }
    }

    void writeSnapshot() {
        inTransaction(dayClosing::writeSnapshot);
    }

    void inTransaction(Runnable work) {
        callAs(TELLER, () -> tx.execute(s -> {
            work.run();
            return null;
        }));
    }

    Map<String, BigDecimal> current() {
        var result = new HashMap<String, BigDecimal>();
        callAs(TELLER, balances::current).forEach(b -> result.put(b.glAccountCode() + " " + b.branchCode(), b.balance().amount()));
        return result;
    }

    Map<String, BigDecimal> snapshot(LocalDate date) {
        return owner.fetch("select gl_account_code || ' ' || branch_code, balance from gl_balance_snapshot"
                + " where tenant_id = ? and business_date = ?", TENANT, date)
                .intoMap(r -> r.get(0, String.class), r -> r.get(1, BigDecimal.class));
    }
}
