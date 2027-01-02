package id.cbs.syariah.deposit;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.deposit.MovementRefusedException.Code;
import id.cbs.syariah.ledger.Ledger;
import id.cbs.syariah.ledger.Posting;
import id.cbs.syariah.ledger.PostingAmount;
import id.cbs.syariah.ledger.PostingsHeldException;
import id.cbs.syariah.ledger.TransactionType;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.shared.Money;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.UnexpectedRollbackException;

/** Issue #53, R12 to R17: cash in and out of an account. The product asks for 100 first, and 20 to remain. */
class CashMovementIntegrationTests extends TabunganTest {

    /** Works in another branch than the account's. */
    static final StaffUser TELLER_003 = staff(A, "ujta.teller3", "003", StaffRole.TELLER);

    @Autowired
    JooqAccounts accounts;

    @Autowired
    JooqMovements jooqMovements;

    @Autowired
    JooqProducts products;

    @Autowired
    TabunganContext context;

    final ExecutorService pool = Executors.newFixedThreadPool(2);

    @BeforeEach
    void anAccount() throws Exception {
        open(A, CIF);
    }

    @AfterEach
    void stopThreads() {
        pool.shutdownNow();
    }

    static void assertRefused(Code code, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(MovementRefusedException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    void assertNothingMoved() {
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("0");
        assertThat(count("tabungan_movement", A)).isZero();
        assertThat(count("journal", A)).isZero();
    }

    // R12, R17

    @Test
    void balanceMovementAndJournalChangeTogether() {
        var deposited = deposit(teller(A), ACCOUNT, "1500.50", "k1");
        var withdrawn = withdraw(teller(A), ACCOUNT, "400.25", "k2");

        assertThat(deposited).isEqualTo(new MovementResult(1, Money.of("1500.50"), false));
        assertThat(withdrawn).isEqualTo(new MovementResult(2, Money.of("1100.25"), false));
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("1100.25");
        var movements = movements(A, ACCOUNT);
        assertThat(movements.getValues("type", String.class)).containsExactly("CASH_DEPOSIT", "CASH_WITHDRAWAL");
        var second = movements.get(1);
        assertThat(second.get("sequence")).isEqualTo(2);
        assertThat(second.get("amount")).hasToString("-400.25");
        assertThat(second.get("balance_after")).hasToString("1100.25");
        assertThat(second.get("business_date")).hasToString("2020-01-03");
        assertThat(second.get("occurred_at")).isNotNull();
        assertThat(second.get("made_by")).isEqualTo("ujta.teller");
        assertThat(second.get("cash_branch_code")).isEqualTo("002");
        assertThat(second.get("journal_number")).isEqualTo(2L);
        assertThat(second.get("idempotency_key")).isEqualTo("k2");
        assertThat(second.get("reverses")).isNull();

        var journals = owner.fetch("select transaction_type || ' ' || product || ' ' || reference from journal where tenant_id = ? order by number", A);
        assertThat(journals.getValues(0, String.class)).containsExactly(
                "TABUNGAN_CASH_DEPOSIT TABUNGAN_WADIAH " + ACCOUNT, "TABUNGAN_CASH_WITHDRAWAL TABUNGAN_WADIAH " + ACCOUNT);
        assertThat(controlAccount(A)).containsExactly("002 1100.25");
    }

    @Test
    void cashInAnotherBranchGoesThroughTheAccountBetweenBranches() {
        deposit(TELLER_003, ACCOUNT, "100", "k1");

        var lines = owner.fetch("select role || ' ' || gl_account_code || ' ' || branch_code || ' ' || side from journal_line"
                + " where tenant_id = ? order by line_number", A).getValues(0, String.class);
        assertThat(lines).containsExactlyInAnyOrder("CASH 101.02 003 DEBIT", "CUSTOMER_ACCOUNT 210.01 002 CREDIT",
                "RAK 190.01 003 CREDIT", "RAK 190.01 002 DEBIT");
        assertThat(movements(A, ACCOUNT).getFirst().get("cash_branch_code")).isEqualTo("003");
        assertThat(controlAccount(A)).containsExactly("002 100.00");
    }

    @Test
    void aFailureAfterwardsLeavesNothing() {
        assertThatThrownBy(() -> callAs(teller(A), () -> tx.execute(s -> {
            cash.deposit(new CashMovement(ACCOUNT, Money.of(100), "002", "k1"));
            throw new IllegalArgumentException("the caller's own part failed");
        }))).isInstanceOf(IllegalArgumentException.class);

        assertNothingMoved();
    }

    @Test
    void cashMovesOnlyInsideTheCallersTransaction() {
        var movement = new CashMovement(ACCOUNT, Money.of(100), "002", "k1");
        assertThatThrownBy(() -> callAs(teller(A), () -> cash.deposit(movement))).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> callAs(teller(A), () -> cash.withdraw(movement))).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void aCallerThatCatchesARefusalCannotCommitItsOwnPart() {
        assertThatThrownBy(() -> callAs(teller(A), () -> tx.execute(s -> {
            try {
                cash.withdraw(new CashMovement(ACCOUNT, Money.of(1), "002", "k1"));
            } catch (MovementRefusedException e) {
                // swallowed on purpose
            }
            return null;
        }))).isInstanceOf(UnexpectedRollbackException.class);
    }

    @Test
    void anUnknownAccountIsRefused() {
        assertRefused(Code.ACCOUNT_NOT_FOUND, () -> deposit(teller(A), ACCOUNT_2, "100", "k1"));
    }

    // R13

    @Test
    void theFirstDepositReachesTheMinimum() {
        assertRefused(Code.BELOW_MINIMUM_FIRST_DEPOSIT, () -> deposit(teller(A), ACCOUNT, "99.99", "k1"));
        assertNothingMoved();

        deposit(teller(A), ACCOUNT, "100.00", "k1");
        // Later ones may be smaller.
        deposit(teller(A), ACCOUNT, "0.01", "k2");
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("100.01");
    }

    @Test
    void theMinimumAppliesAgainOnceTheFirstDepositIsReversed() throws Exception {
        long journal = deposit(teller(A), ACCOUNT, "100", "k1").journalNumber();
        approve(hq2(A), askedToReverse(A, journal)).andExpect(status().isOk());

        assertRefused(Code.BELOW_MINIMUM_FIRST_DEPOSIT, () -> deposit(teller(A), ACCOUNT, "99.99", "k2"));
        deposit(teller(A), ACCOUNT, "100", "k3");
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("100");
    }

    @Test
    void aWithdrawalLeavesTheMinimumBalance() {
        deposit(teller(A), ACCOUNT, "100", "k1");

        assertRefused(Code.BELOW_MINIMUM_BALANCE, () -> withdraw(teller(A), ACCOUNT, "80.01", "k2"));
        assertThat(count("journal", A)).isOne();
        assertThat(count("tabungan_movement", A)).isOne();

        withdraw(teller(A), ACCOUNT, "80.00", "k2");
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("20");
    }

    // R14

    @Test
    void aRepeatedWithdrawalIsAnsweredEvenWhenTheBalanceNoLongerAllowsIt() {
        deposit(teller(A), ACCOUNT, "100", "k1");
        withdraw(teller(A), ACCOUNT, "50", "k2");
        deposit(teller(A), ACCOUNT, "1", "k3");
        businessDate(A, DAY_2);

        // 51 remain, so another 50 would be refused. The answer is that of the first call, not today's balance.
        assertThat(withdraw(teller(A), ACCOUNT, "50", "k2")).isEqualTo(new MovementResult(2, Money.of(50), true));

        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("51");
        assertThat(count("journal", A)).isEqualTo(3);
    }

    @Test
    void aKeyUsedForAnythingElseIsRefused() throws Exception {
        open(A, HIGH);
        deposit(teller(A), ACCOUNT, "100", "k1");

        assertRefused(Code.IDEMPOTENCY_KEY_REUSED, () -> deposit(teller(A), ACCOUNT, "100.01", "k1"));
        assertRefused(Code.IDEMPOTENCY_KEY_REUSED, () -> withdraw(teller(A), ACCOUNT, "100", "k1"));
        assertRefused(Code.IDEMPOTENCY_KEY_REUSED, () -> deposit(teller(A), ACCOUNT_2, "100", "k1"));
        assertRefused(Code.IDEMPOTENCY_KEY_REUSED, () -> deposit(TELLER_003, ACCOUNT, "100", "k1"));

        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("100");
        assertThat(balance(A, ACCOUNT_2)).isEqualByComparingTo("0");
        assertThat(count("journal", A)).isOne();
    }

    /** Starts the calls while the account is locked, so that all of them wait for it before any goes on. */
    List<Future<MovementResult>> atOnce(List<Callable<MovementResult>> calls) {
        return owner.transactionResult(t -> {
            t.dsl().execute("select 1 from tabungan_account where tenant_id = ? for update", A);
            var started = new ArrayList<Future<MovementResult>>();
            calls.forEach(call -> started.add(pool.submit(call)));
            awaitLockWaits(calls.size());
            return started;
        });
    }

    @Test
    void twoIdenticalCallsAtOnceMoveMoneyOnce() throws Exception {
        Callable<MovementResult> call = () -> deposit(teller(A), ACCOUNT, "100", "k1");

        var results = new ArrayList<MovementResult>();
        for (var future : atOnce(List.of(call, call))) {
            results.add(future.get(20, TimeUnit.SECONDS));
        }

        assertThat(results).extracting(MovementResult::alreadyDone).containsExactlyInAnyOrder(false, true);
        assertThat(results).extracting(MovementResult::journalNumber).containsOnly(1L);
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("100");
    }

    @Test
    void theSameKeyOnTwoAccountsAtOnceMovesMoneyOnOne() throws Exception {
        open(A, HIGH);

        int refused = 0;
        for (var future : atOnce(List.of(() -> deposit(teller(A), ACCOUNT, "100", "k1"), () -> deposit(teller(A), ACCOUNT_2, "100", "k1")))) {
            try {
                future.get(20, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOfSatisfying(MovementRefusedException.class,
                        r -> assertThat(r.code()).isEqualTo(Code.IDEMPOTENCY_KEY_REUSED));
                refused++;
            }
        }

        assertThat(refused).isOne();
        assertThat(count("journal", A)).isOne();
        assertThat(balance(A, ACCOUNT).add(balance(A, ACCOUNT_2))).isEqualByComparingTo("100");
    }

    /** A journal that someone posted around this module is never taken for a movement already made. */
    @Test
    void aJournalWithoutItsMovementIsAnError() {
        callAs(teller(A), () -> tx.execute(s -> ledger.post(new Posting(TransactionType.TABUNGAN_CASH_DEPOSIT, "TABUNGAN_WADIAH", "k1", ACCOUNT,
                List.of(new PostingAmount("CASH", "002", Money.of(100)), new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(100)))))));

        assertThatThrownBy(() -> deposit(teller(A), ACCOUNT, "100", "k1")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("without its movement");

        assertThat(count("tabungan_movement", A)).isZero();
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("0");
    }

    // R15

    @Test
    void ofTwoWithdrawalsAtOnceOnlyTheOneThatFitsSucceeds() throws Exception {
        deposit(teller(A), ACCOUNT, "100", "k1");

        int refused = 0;
        for (var future : atOnce(List.of(() -> withdraw(teller(A), ACCOUNT, "50", "k2"), () -> withdraw(teller(A), ACCOUNT, "50", "k3")))) {
            try {
                future.get(20, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOfSatisfying(MovementRefusedException.class,
                        r -> assertThat(r.code()).isEqualTo(Code.BELOW_MINIMUM_BALANCE));
                refused++;
            }
        }

        assertThat(refused).isOne();
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("50");
    }

    // R16

    @Test
    void whileEodRunsMovementsAreRefusedAndLeaveNothing() {
        owner.execute("update business_date set eod_running = true where tenant_id = ?", A);

        assertThatThrownBy(() -> deposit(teller(A), ACCOUNT, "100", "k1")).isInstanceOf(PostingsHeldException.class);
        assertNothingMoved();

        owner.execute("update business_date set eod_running = false where tenant_id = ?", A);
        deposit(teller(A), ACCOUNT, "100", "k1");
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("100");
    }

    @Test
    void aMovementThatWaitedWhileTheDateMovedCarriesTheDateOfItsJournal() throws Exception {
        var waiting = owner.transactionResult(t -> {
            t.dsl().execute("select 1 from tabungan_account where tenant_id = ? for update", A);
            var started = pool.submit(() -> deposit(teller(A), ACCOUNT, "100", "k1"));
            awaitLockWaits(1);
            t.dsl().execute("update business_date set business_date = ? where tenant_id = ?", DAY_2, A);
            return started;
        });
        waiting.get(20, TimeUnit.SECONDS);

        assertThat(owner.fetchSingle("select business_date from journal where tenant_id = ?", A).get(0, LocalDate.class)).isEqualTo(DAY_2);
        assertThat(movements(A, ACCOUNT).getFirst().get("business_date", LocalDate.class)).isEqualTo(DAY_2);
    }

    /** The date moves after this module's last look and before the ledger holds its counter. */
    @Test
    void theDateIsReadOnlyOnceTheLedgerHoldsIt() {
        Ledger late = posting -> {
            businessDate(A, DAY_2);
            return ledger.post(posting);
        };
        var movesLate = new CashMovements(accounts, jooqMovements, products, late, context);

        callAs(teller(A), () -> tx.execute(s -> movesLate.deposit(new CashMovement(ACCOUNT, Money.of(100), "002", "k1"))));

        assertThat(owner.fetchSingle("select business_date from journal where tenant_id = ?", A).get(0, LocalDate.class)).isEqualTo(DAY_2);
        assertThat(movements(A, ACCOUNT).getFirst().get("business_date", LocalDate.class)).isEqualTo(DAY_2);
    }

    // R17

    @Test
    void theBalanceOnAPastDateFollowsFromTheMovements() {
        deposit(teller(A), ACCOUNT, "100", "k1");
        withdraw(teller(A), ACCOUNT, "30", "k2");
        businessDate(A, DAY_3);
        deposit(teller(A), ACCOUNT, "5", "k3");

        for (var expected : List.of(List.of(DAY_1.minusDays(1), "0"), List.of(DAY_1, "70"), List.of(DAY_2, "70"), List.of(DAY_3, "75"))) {
            var held = owner.fetchSingle("select coalesce((select balance_after from tabungan_movement where tenant_id = ?"
                    + " and account_number = ? and business_date <= ? order by sequence desc limit 1), 0)", A, ACCOUNT, expected.getFirst());
            assertThat(held.get(0, java.math.BigDecimal.class)).as("on %s", expected.getFirst()).isEqualByComparingTo((String) expected.get(1));
        }
    }

    @Test
    void malformedCallsAreProgrammingErrors() {
        assertThatThrownBy(() -> new CashMovement(ACCOUNT, Money.ZERO, "002", "k")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CashMovement(ACCOUNT, Money.of(-1), "002", "k")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CashMovement(ACCOUNT, Money.of(1), "002", " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CashMovement(ACCOUNT, Money.of(1), "002", "k".repeat(101))).isInstanceOf(IllegalArgumentException.class);
        assertThat(new CashMovement(ACCOUNT, Money.of(1), "002", "k").toString()).doesNotContain(ACCOUNT);
    }
}
