package id.cbs.syariah.eod;

import static id.cbs.syariah.security.TestStaff.callAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** Issue #21, R11 and R22: EOD over several business dates, with what goes wrong in between. */
class EodScenarioTests extends EodTest {

    @Test
    void fourBusinessDatesWithAMismatchAnInterruptionAndAnotherTenantAtWork() throws Exception {
        var stop = new AtomicBoolean();
        var posted = new AtomicInteger();
        var failure = new AtomicReference<Throwable>();
        var tenantB = Thread.ofPlatform().start(() -> {
            try {
                while (!stop.get()) {
                    deposit(B, "b" + posted.incrementAndGet(), "002", "10");
                }
            } catch (Throwable e) {
                failure.set(e);
            }
        });
        try {
            // Friday closes over the weekend.
            deposit(A, "a1", "002", "1000");
            deposit(A, "a2", "001", "250.50");
            assertClosed(close(A, FRIDAY, MONDAY), A, FRIDAY, MONDAY);

            // Monday: the subledger says 5 more than the GL. The date stays, and work goes on.
            deposit(A, "a3", "002", "100");
            testProduct.add(A, "002", Money.of(5));
            var failed = close(A, MONDAY, TUESDAY);
            assertThat(failed.get("status")).isEqualTo("FAILED");
            assertThat(failed.get("failure_code")).isEqualTo("CONTROL_ACCOUNT_MISMATCH");
            assertThat(businessDate(A)).isEqualTo(MONDAY);

            // The missing journal is posted, and another deposit made, before the second run.
            callAs(teller(A), () -> tx.execute(s -> ledger.post(posting("fix", "002", "5"))));
            deposit(A, "a4", "003", "70");
            assertClosed(close(A, MONDAY, TUESDAY), A, MONDAY, TUESDAY);
            assertThat(snapshot(A, MONDAY)).containsEntry("230.01 002", new BigDecimal("-1105.00"))
                    .containsEntry("230.01 003", new BigDecimal("-70.00"));

            // Tuesday: a run that died half way, with a snapshot older than the last deposit.
            deposit(A, "a5", "002", "1");
            dieDuringARun();
            assertClosed(close(A, TUESDAY, TUESDAY.plusDays(1)), A, TUESDAY, TUESDAY.plusDays(1));

            // Wednesday has no postings, and keeps every balance.
            var wednesday = TUESDAY.plusDays(1);
            assertClosed(close(A, wednesday, wednesday.plusDays(1)), A, wednesday, wednesday.plusDays(1));
            assertThat(snapshot(A, wednesday)).isEqualTo(snapshot(A, TUESDAY));
        } finally {
            stop.set(true);
            tenantB.join();
        }
        assertThat(failure.get()).as("tenant B was never held").isNull();
        assertThat(posted.get()).isGreaterThan(5);
        assertThat(businessDate(B)).isEqualTo(FRIDAY);
        assertThat(owner.fetchValue("select count(*) from eod_run where tenant_id = ?", B)).isEqualTo(0L);
        // B closes its Friday afterwards, with everything it posted.
        assertClosed(close(B, FRIDAY, MONDAY), B, FRIDAY, MONDAY);
    }

    /** Leaves what a process that stopped after the first step leaves: a run without its lock, and a snapshot. */
    void dieDuringARun() {
        owner.execute("insert into eod_run (tenant_id, business_date, next_business_date, status, started_at, approval_request_id)"
                + " values (?, ?, ?, 'RUNNING', now(), 1)", A, TUESDAY, TUESDAY.plusDays(1));
        owner.execute("update business_date set eod_running = true where tenant_id = ?", A);
        owner.execute("insert into gl_balance_snapshot (tenant_id, business_date, gl_account_code, branch_code, balance)"
                + " values (?, ?, '230.01', '002', -1)", A, TUESDAY);
    }

    @Test
    void aSecondRunLeavesWhatAFirstRunThatSucceededWouldHaveLeft() throws Exception {
        for (var tenant : List.of(A, B)) {
            deposit(tenant, "k1", "002", "100");
        }
        testProduct.add(A, "002", Money.of(1));
        assertThat(close(A, FRIDAY, MONDAY).get("status")).isEqualTo("FAILED");
        testProduct.add(A, "002", Money.of(-1));
        for (var tenant : List.of(A, B)) {
            deposit(tenant, "k2", "001", "40");
            assertClosed(close(tenant, FRIDAY, MONDAY), tenant, FRIDAY, MONDAY);
        }

        assertThat(snapshot(A, FRIDAY)).isEqualTo(snapshot(B, FRIDAY)).isNotEmpty();
        assertThat(owner.fetchValue("select count(*) from journal where tenant_id = ?", A))
                .isEqualTo(owner.fetchValue("select count(*) from journal where tenant_id = ?", B));
    }

    /** Issue #20, R18: a journal that never reached the subledger is corrected by reversing it. */
    @Test
    void aReversalCorrectsAMismatchAndEodThenCompletes() throws Exception {
        deposit(A, "k1", "002", "100");
        long wrong = callAs(teller(A), () -> tx.execute(s -> ledger.post(posting("salah", "001", "40")))).number();
        assertThat(close(A, FRIDAY, MONDAY).get("failure_code")).isEqualTo("CONTROL_ACCOUNT_MISMATCH");

        approve(hq2(A), askedToReverse(A, wrong)).andExpect(status().isOk());

        assertClosed(close(A, FRIDAY, MONDAY), A, FRIDAY, MONDAY);
        assertThat(snapshot(A, FRIDAY)).containsEntry("230.01 001", new BigDecimal("0.00"))
                .containsEntry("230.01 002", new BigDecimal("-100.00"));
    }

    /** Issue #20, R18: the correction lands on today's date, and the subledger follows it. */
    @Test
    void reversingAJournalOfAClosedDateLeavesItsSnapshotAlone() throws Exception {
        long number = deposit(A, "k1", "002", "100");
        deposit(A, "k2", "002", "30");
        assertClosed(close(A, FRIDAY, MONDAY), A, FRIDAY, MONDAY);
        var friday = snapshot(A, FRIDAY);

        approve(hq2(A), askedToReverse(A, number)).andExpect(status().isOk());

        assertThat(testProduct.balances.get(A)).containsEntry("002", Money.of(30));
        assertClosed(close(A, MONDAY, TUESDAY), A, MONDAY, TUESDAY);
        assertThat(snapshot(A, FRIDAY)).isEqualTo(friday).containsEntry("230.01 002", new BigDecimal("-130.00"));
        assertThat(snapshot(A, MONDAY)).containsEntry("230.01 002", new BigDecimal("-30.00"));
    }
}
