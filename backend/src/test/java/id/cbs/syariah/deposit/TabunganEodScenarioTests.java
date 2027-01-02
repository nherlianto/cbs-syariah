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
import java.time.LocalDate;
import java.util.List;
import org.jooq.Record;
import org.junit.jupiter.api.Test;

/** Issue #53, R18 and R28: EOD with tabungan wadiah, over several business dates. */
class TabunganEodScenarioTests extends TabunganTest {

    void assertCompleted(Record run, LocalDate next) {
        assertThat(run.get("status")).as("run %s", run).isEqualTo("COMPLETED");
        assertThat(owner.fetchValue("select business_date from business_date where tenant_id = ?", A)).hasToString(next.toString());
    }

    /** The credit that the snapshot of a date holds for the customers of each branch. */
    List<String> snapshot(LocalDate date) {
        return owner.fetch("select branch_code || ' ' || -balance from gl_balance_snapshot where tenant_id = ? and business_date = ?"
                + " and gl_account_code = '210.01' order by 1", A, date).getValues(0, String.class);
    }

    @Test
    void threeBusinessDatesWithAReversalOfAnEarlierDatesDeposit() throws Exception {
        var account = open(A, CIF);
        var other = open(A, OTHER);
        var second = open(A, HIGH);

        // Friday: two customers of branch 002 and one of 001, and cash for branch 002 taken in by branch 003.
        long wrong = deposit(teller(A), account, "1000", "k1").journalNumber();
        deposit(staff(A, "ujta.teller3", "003", StaffRole.TELLER), account, "250.50", "k2");
        deposit(teller(A), other, "100", "k3");
        deposit(teller(A), second, "500", "k6");
        assertCompleted(close(A, DAY_1, DAY_2), DAY_2);
        assertThat(snapshot(DAY_1)).containsExactly("001 100.00", "002 1750.50");

        // Monday: Friday's first deposit was a mistake.
        withdraw(teller(A), account, "50.50", "k4");
        approve(hq2(A), askedToReverse(A, wrong)).andExpect(status().isOk());
        assertCompleted(close(A, DAY_2, DAY_3), DAY_3);
        assertThat(snapshot(DAY_1)).containsExactly("001 100.00", "002 1750.50");
        assertThat(snapshot(DAY_2)).containsExactly("001 100.00", "002 700.00");

        // Tuesday: one movement.
        withdraw(teller(A), other, "80", "k5");
        assertCompleted(close(A, DAY_3, DAY_3.plusDays(1)), DAY_3.plusDays(1));
        assertThat(snapshot(DAY_3)).containsExactly("001 20.00", "002 700.00");

        assertThat(balance(A, account)).isEqualByComparingTo("200");
        assertThat(movements(A, account)).extracting(m -> m.get("business_date").toString() + " " + m.get("balance_after")).containsExactly(
                "2020-01-03 1000.00", "2020-01-03 1250.50", "2020-01-06 1200.00", "2020-01-06 200.00");
    }

    @Test
    void aJournalThatNoAccountKnowsOfStopsEodUntilItIsReversed() throws Exception {
        open(A, CIF);
        deposit(teller(A), ACCOUNT, "100", "k1");
        long stray = callAs(teller(A), () -> tx.execute(s -> ledger.post(new Posting(TransactionType.TABUNGAN_CASH_DEPOSIT, "TABUNGAN_WADIAH",
                "nyasar", "nyasar", List.of(new PostingAmount("CASH", "002", Money.of(5)),
                        new PostingAmount("CUSTOMER_ACCOUNT", "002", Money.of(5))))))).number();

        assertThat(close(A, DAY_1, DAY_2).get("failure_code")).isEqualTo("CONTROL_ACCOUNT_MISMATCH");
        fetch(hq(A), "/api/eod").andExpect(status().isOk())
                .andExpect(jsonPath("$.latestRun.mismatches.length()").value(1))
                .andExpect(jsonPath("$.latestRun.mismatches[0].product").value("TABUNGAN_WADIAH"))
                .andExpect(jsonPath("$.latestRun.mismatches[0].branchCode").value("002"));

        approve(hq2(A), askedToReverse(A, stray)).andExpect(status().isOk());
        assertCompleted(close(A, DAY_1, DAY_2), DAY_2);
    }
}
