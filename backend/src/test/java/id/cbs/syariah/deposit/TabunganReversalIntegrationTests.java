package id.cbs.syariah.deposit;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.ledger.Posting;
import id.cbs.syariah.ledger.PostingAmount;
import id.cbs.syariah.ledger.TransactionType;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.shared.Money;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Issue #53, R19, R20 and C4: reversing a journal undoes the customer's movement, or nothing happens. */
class TabunganReversalIntegrationTests extends TabunganTest {

    @BeforeEach
    void anAccount() throws Exception {
        open(A, CIF);
    }

    @Test
    void aReversedDepositIsTakenBackOnTheReversalsDate() throws Exception {
        long journal = deposit(teller(A), ACCOUNT, "1000", "k1").journalNumber();
        deposit(teller(A), ACCOUNT, "300", "k2");
        businessDate(A, DAY_2);

        approve(hq2(A), askedToReverse(A, journal)).andExpect(status().isOk());

        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("300");
        var undone = movements(A, ACCOUNT).getLast();
        assertThat(undone.get("sequence")).isEqualTo(3);
        assertThat(undone.get("type")).isEqualTo("REVERSAL");
        assertThat(undone.get("amount")).hasToString("-1000.00");
        assertThat(undone.get("balance_after")).hasToString("300.00");
        assertThat(undone.get("reverses")).isEqualTo(1);
        assertThat(undone.get("business_date")).hasToString("2020-01-06");
        assertThat(undone.get("made_by")).isEqualTo("ujta.hq2");
        assertThat(undone.get("cash_branch_code")).isEqualTo("002");
        assertThat(undone.get("journal_number")).isNull();
        assertThat(controlAccount(A)).containsExactly("002 300.00");
    }

    @Test
    void theReversalKeepsTheBranchWhereTheCashWasTaken() throws Exception {
        long journal = deposit(staff(A, "ujta.teller3", "003", StaffRole.TELLER), ACCOUNT, "100", "k1").journalNumber();

        approve(hq2(A), askedToReverse(A, journal)).andExpect(status().isOk());

        assertThat(movements(A, ACCOUNT).getLast().get("cash_branch_code")).isEqualTo("003");
    }

    @Test
    void aReversedWithdrawalIsPutBack() throws Exception {
        deposit(teller(A), ACCOUNT, "1000", "k1");
        long journal = withdraw(teller(A), ACCOUNT, "400", "k2").journalNumber();

        approve(hq2(A), askedToReverse(A, journal)).andExpect(status().isOk());

        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("1000");
        assertThat(movements(A, ACCOUNT).getLast().get("amount")).hasToString("400.00");
        assertThat(controlAccount(A)).containsExactly("002 1000.00");
    }

    @Test
    void aReversalMayLeaveLessThanTheMinimumBalanceDownToZero() throws Exception {
        long first = deposit(teller(A), ACCOUNT, "100", "k1").journalNumber();
        long second = deposit(teller(A), ACCOUNT, "10", "k2").journalNumber();

        // The minimum is 20.
        approve(hq2(A), askedToReverse(A, first)).andExpect(status().isOk());
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("10");
        approve(hq2(A), askedToReverse(A, second)).andExpect(status().isOk());
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("0");
    }

    @Test
    void aDepositAlreadyWithdrawnIsNotReversedUntilTheMoneyIsBack() throws Exception {
        long journal = deposit(teller(A), ACCOUNT, "1000", "k1").journalNumber();
        withdraw(teller(A), ACCOUNT, "500", "k2");
        long request = askedToReverse(A, journal);

        approve(hq2(A), request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BALANCE_ALREADY_USED"));

        assertThat(requestStatus(request)).isEqualTo("PENDING");
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("500");
        assertThat(count("tabungan_movement", A)).isEqualTo(2);
        assertThat(count("journal", A)).isEqualTo(2);

        // The customer pays it back, and the same request goes through.
        deposit(teller(A), ACCOUNT, "500", "k3");
        approve(hq2(A), request).andExpect(status().isOk());
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("0");
    }

    /** Both approvals of one journal wait for the account, so neither sees the other's movement beforehand. */
    @Test
    void twoReversalsAtOnceUndoOnce() throws Exception {
        long journal = deposit(teller(A), ACCOUNT, "100", "k1").journalNumber();
        deposit(teller(A), ACCOUNT, "500", "k2");
        long request = askedToReverse(A, journal);
        // A second request for the same journal, which the approval module would not let anyone make.
        long twin = owner.fetchSingle("insert into approval_request (tenant_id, kind, subject_type, subject_id, maker, maker_branch_code,"
                + " branch_code, before, after, made_at, business_date, last_decision_date, status) select tenant_id, kind, subject_type,"
                + " '0' || subject_id, maker, maker_branch_code, branch_code, before, after, made_at, business_date, last_decision_date, status"
                + " from approval_request where id = ? returning id", request).get(0, Long.class);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var answers = owner.transactionResult(t -> {
                t.dsl().execute("select 1 from tabungan_account where tenant_id = ? for update", A);
                var started = List.of(request, twin).stream().map(id -> pool.submit(
                        () -> approve(hq2(A), id).andReturn().getResponse().getStatus())).toList();
                awaitLockWaits(2);
                return started;
            });
            assertThat(List.of(answers.get(0).get(20, TimeUnit.SECONDS), answers.get(1).get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }

        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("500");
        assertThat(movements(A, ACCOUNT).getValues("type", String.class)).containsExactly("CASH_DEPOSIT", "CASH_DEPOSIT", "REVERSAL");
        assertThat(controlAccount(A)).containsExactly("002 500.00");
    }

    @Test
    void aJournalWithoutAMovementIsReversedAndChangesNoBalance() throws Exception {
        deposit(teller(A), ACCOUNT, "100", "k1");
        long other = callAs(teller(A), () -> tx.execute(s -> ledger.post(new Posting(TransactionType.TABUNGAN_CASH_DEPOSIT, "TABUNGAN_MUDHARABAH",
                "lain", ACCOUNT, List.of(new PostingAmount("CASH", "002", Money.of(7)), new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(7)))))))
                .number();

        approve(hq2(A), askedToReverse(A, other)).andExpect(status().isOk());

        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("100");
        assertThat(count("tabungan_movement", A)).isOne();
    }
}
