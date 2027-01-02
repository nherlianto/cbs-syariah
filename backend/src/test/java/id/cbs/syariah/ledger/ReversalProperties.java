package id.cbs.syariah.ledger;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;

import id.cbs.syariah.CbsSyariahApplication;
import id.cbs.syariah.TestDatabase;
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
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.transaction.support.TransactionTemplate;

/** Issue #20, R18: reversing journals brings every GL account in every branch back to where it was. */
class ReversalProperties {

    static final String TENANT = "ujrp";
    static final StaffUser STAFF = staff(TENANT, "ujrp.hq", "001", StaffRole.HQ);

    static ConfigurableApplicationContext context;
    static Ledger ledger;
    static Reversals reversals;
    static GlBalances balances;
    static TransactionTemplate tx;

    @BeforeContainer
    static void start() {
        var args = new ArrayList<String>();
        TestDatabase.SHARED.register((name, value) -> args.add("--" + name + "=" + value.get()));
        args.add("--server.port=0");
        context = new SpringApplicationBuilder(CbsSyariahApplication.class).run(args.toArray(String[]::new));
        ledger = context.getBean(Ledger.class);
        reversals = context.getBean(Reversals.class);
        balances = context.getBean(GlBalances.class);
        tx = context.getBean(TransactionTemplate.class);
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

    /** One part of a journal: cash in one branch for customers of up to three branches. */
    record Movement(boolean deposit, String cashBranch, Map<String, BigDecimal> accounts) {}

    @Provide
    Arbitrary<List<Movement>> movements() {
        var branch = Arbitraries.of("001", "002", "003");
        var amount = Arbitraries.bigDecimals().between(new BigDecimal("0.01"), new BigDecimal("999999999.99")).ofScale(2);
        return Combinators.combine(Arbitraries.of(true, false), branch, Arbitraries.maps(branch, amount).ofMinSize(1).ofMaxSize(3))
                .as(Movement::new).list().ofMinSize(1).ofMaxSize(4);
    }

    @Property(tries = 25)
    void reversingEveryJournalRestoresEveryBalance(@ForAll("movements") List<Movement> kept, @ForAll("movements") List<Movement> reversed) {
        for (int i = 0; i < kept.size(); i++) {
            post("kept" + i, kept.get(i));
        }
        var before = current();
        assertThat(before).isNotEmpty();
        var numbers = new ArrayList<Long>();
        for (int i = 0; i < reversed.size(); i++) {
            numbers.add(post("reversed" + i, reversed.get(i)));
        }

        for (var number : numbers) {
            var reversal = callAs(STAFF, () -> tx.execute(s -> reversals.reverse(number, STAFF.username())));
            assertThat(reversal.number()).isGreaterThan(numbers.getLast());
        }

        // An account that only the reversed journals touched has a balance of zero, where it had none before.
        var after = current();
        after.values().removeIf(balance -> balance.signum() == 0);
        before.values().removeIf(balance -> balance.signum() == 0);
        assertThat(after).isEqualTo(before);
    }

    static long post(String key, Movement m) {
        var type = m.deposit() ? TransactionType.TABUNGAN_CASH_DEPOSIT : TransactionType.TABUNGAN_CASH_WITHDRAWAL;
        var amounts = new ArrayList<PostingAmount>();
        var total = m.accounts().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        amounts.add(new PostingAmount("CASH", m.cashBranch(), new Money(total)));
        m.accounts().forEach((branch, amount) -> amounts.add(new PostingAmount("CUSTOMER_ACCOUNT", branch, new Money(amount))));
        return callAs(STAFF, () -> tx.execute(s -> ledger.post(new Posting(type, "TABUNGAN_WADIAH", key, key, amounts)))).number();
    }

    static Map<String, BigDecimal> current() {
        var result = new HashMap<String, BigDecimal>();
        callAs(STAFF, balances::current).forEach(b -> result.put(b.glAccountCode() + " " + b.branchCode(), b.balance().amount()));
        return result;
    }
}
