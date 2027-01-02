package id.cbs.syariah.deposit;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;

import id.cbs.syariah.CbsSyariahApplication;
import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.approval.ApprovalConflictException;
import id.cbs.syariah.approval.ApprovalHandler;
import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.ledger.BranchTotal;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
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

/** Issue #53, R28: whatever is asked, balances, movements and the control account agree, and none is negative. */
class TabunganProperties {

    static final String TENANT = "ujtp";
    static final StaffUser STAFF = staff(TENANT, "ujtp.hq", "001", StaffRole.HQ);
    static final List<String> BRANCHES = List.of("001", "002", "003");
    /** The branch of each account: two share one. */
    static final List<String> HOMES = List.of("001", "002", "002");

    static ConfigurableApplicationContext context;
    static TabunganCash cash;
    static WadiahSubledger subledger;
    static ApprovalHandler reversals;
    static TransactionTemplate tx;
    static final DSLContext OWNER = TestDatabase.SHARED.owner();

    @BeforeContainer
    static void start() {
        var args = new ArrayList<String>();
        TestDatabase.SHARED.register((name, value) -> args.add("--" + name + "=" + value.get()));
        args.add("--server.port=0");
        context = new SpringApplicationBuilder(CbsSyariahApplication.class).run(args.toArray(String[]::new));
        cash = context.getBean(TabunganCash.class);
        subledger = context.getBean(WadiahSubledger.class);
        tx = context.getBean(TransactionTemplate.class);
        reversals = context.getBeansOfType(ApprovalHandler.class).values().stream()
                .filter(h -> h.kind().equals("JOURNAL_REVERSAL")).findFirst().orElseThrow();
    }

    @AfterContainer
    static void stop() {
        TabunganTestData.reset(TENANT);
        OWNER.execute("truncate audit_record");
        if (context != null) {
            context.close();
        }
    }

    /** Three accounts of a product that asks for 100 first and 20 to remain. */
    @BeforeTry
    void threeAccounts() {
        TabunganTestData.reset(TENANT);
        TabunganTestData.tenant(TENANT, LocalDate.of(2020, 1, 1));
        TabunganTestData.product(TENANT, "UJI", 1, "100", "20");
        for (int i = 0; i < HOMES.size(); i++) {
            OWNER.execute("insert into tabungan_account (tenant_id, account_number, cif_number, product_code, product_version, branch_code,"
                    + " opened_on, balance, akad_confirmed, maker, checker, approval_request_id, created_at) values (?, ?, '0000000001', 'UJI',"
                    + " 1, ?, date '2020-01-01', 0, true, 'uji.1', 'uji.2', 1, now())", TENANT, AccountNumbers.of(i + 1), HOMES.get(i));
        }
    }

    enum Kind { DEPOSIT, WITHDRAW, REVERSE }

    /** @param target the account, or for a reversal which of the journals posted so far */
    record Step(Kind kind, int target, String cashBranch, BigDecimal amount) {}

    @Provide
    Arbitrary<List<Step>> steps() {
        // Small amounts, so that minimums and reversals of money already used come up often.
        var amount = Arbitraries.bigDecimals().between(new BigDecimal("0.01"), new BigDecimal("250")).ofScale(2);
        return Combinators.combine(Arbitraries.of(Kind.DEPOSIT, Kind.DEPOSIT, Kind.WITHDRAW, Kind.REVERSE), Arbitraries.integers().between(0, 30),
                Arbitraries.of(BRANCHES), amount).as(Step::new).list().ofMinSize(5).ofMaxSize(25);
    }

    /** What the test itself expects the accounts to hold. */
    static class Model {
        record Done(int account, BigDecimal amount, long journal) {}

        final BigDecimal[] balances = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        final List<Done> done = new ArrayList<>();
        final List<Done> undone = new ArrayList<>();

        boolean hasDeposit(int account) {
            return done.stream().anyMatch(d -> d.account() == account && d.amount().signum() > 0 && !undone.contains(d));
        }
    }

    @Property(tries = 40)
    void balancesMovementsAndControlAccountAgree(@ForAll("steps") List<Step> steps) {
        var model = new Model();
        for (int i = 0; i < steps.size(); i++) {
            apply(steps.get(i), "k" + i, model);
        }

        for (int i = 0; i < HOMES.size(); i++) {
            var account = OWNER.fetchSingle("select a.balance, (select coalesce(sum(m.amount), 0) from tabungan_movement m"
                    + " where m.tenant_id = a.tenant_id and m.account_number = a.account_number) as moved,"
                    + " (select coalesce(min(m.balance_after), 0) from tabungan_movement m"
                    + " where m.tenant_id = a.tenant_id and m.account_number = a.account_number) as lowest"
                    + " from tabungan_account a where a.tenant_id = ? and a.account_number = ?", TENANT, AccountNumbers.of(i + 1));
            var balance = account.get("balance", BigDecimal.class);
            assertThat(balance).isEqualByComparingTo(model.balances[i]).isEqualByComparingTo(account.get("moved", BigDecimal.class));
            assertThat(account.get("lowest", BigDecimal.class)).isNotNegative();
        }
        List<BranchTotal> totals = callAs(STAFF, () -> tx.execute(s -> subledger.totals()));
        for (var branch : BRANCHES) {
            var expected = IntStream.range(0, HOMES.size()).filter(i -> HOMES.get(i).equals(branch)).mapToObj(i -> model.balances[i])
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(controlAccount(branch)).isEqualByComparingTo(expected);
            // What EOD compares with the control account.
            assertThat(totals.stream().filter(t -> t.branchCode().equals(branch)).map(t -> t.total().amount()).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .isEqualByComparingTo(expected);
        }
    }

    static void apply(Step step, String key, Model model) {
        if (step.kind() == Kind.REVERSE) {
            if (!model.done.isEmpty()) {
                reverse(model.done.get(step.target() % model.done.size()), model);
            }
            return;
        }
        int account = step.target() % HOMES.size();
        boolean deposit = step.kind() == Kind.DEPOSIT;
        var amount = deposit ? step.amount() : step.amount().negate();
        var balance = model.balances[account].add(amount);
        boolean allowed = deposit ? model.hasDeposit(account) || step.amount().compareTo(new BigDecimal("100")) >= 0
                : balance.compareTo(new BigDecimal("20")) >= 0;
        var movement = new CashMovement(AccountNumbers.of(account + 1), new Money(step.amount()), step.cashBranch(), key);
        try {
            var result = callAs(STAFF, () -> tx.execute(s -> deposit ? cash.deposit(movement) : cash.withdraw(movement)));
            assertThat(allowed).as("%s was accepted", step).isTrue();
            model.balances[account] = balance;
            model.done.add(new Model.Done(account, amount, result.journalNumber()));
        } catch (MovementRefusedException e) {
            assertThat(allowed).as("%s was refused: %s", step, e.code()).isFalse();
        }
    }

    static void reverse(Model.Done done, Model model) {
        var balance = model.balances[done.account()].subtract(done.amount());
        boolean allowed = !model.undone.contains(done) && balance.signum() >= 0;
        try {
            callAs(STAFF, () -> tx.execute(s -> {
                reversals.apply(new ApprovalRequest(1, reversals.kind(), "JOURNAL", String.valueOf(done.journal()), null, "uji", null,
                        Map.of("reason", "Uji")), STAFF);
                return null;
            }));
            assertThat(allowed).as("reversal of %s was accepted", done).isTrue();
            model.balances[done.account()] = balance;
            model.undone.add(done);
        } catch (ApprovalConflictException e) {
            assertThat(allowed).as("reversal of %s was refused: %s", done, e.getMessage()).isFalse();
        }
    }

    static BigDecimal controlAccount(String branch) {
        return (BigDecimal) OWNER.fetchValue("select coalesce(sum(case when side = 'CREDIT' then amount else -amount end), 0) from journal_line"
                + " where tenant_id = ? and gl_account_code = '210.01' and branch_code = ?", TENANT, branch);
    }
}
