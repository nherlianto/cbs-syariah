package id.cbs.syariah.eod;

import static id.cbs.syariah.security.TestStaff.callAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.ledger.PostingRejectedException;
import id.cbs.syariah.ledger.PostingsHeldException;
import id.cbs.syariah.security.SystemActor;
import id.cbs.syariah.security.TenantScope;
import id.cbs.syariah.shared.Money;
import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.UnexpectedRollbackException;

/** Issue #21, R5 and R6: no posting gets past EOD, and none is cut off by it. */
class PostingsHeldIntegrationTests extends EodTest {

    @Autowired
    TenantScope tenantScope;

    @Autowired
    DSLContext dsl;

    final ExecutorService pool = Executors.newFixedThreadPool(2);

    @AfterEach
    void stopThreads() {
        pool.shutdownNow();
    }

    void hold(String tenant) {
        owner.execute("update business_date set eod_running = true where tenant_id = ?", tenant);
    }

    long journals(String tenant) {
        return (Long) owner.fetchValue("select count(*) from journal where tenant_id = ?", tenant);
    }

    /** Waits until a database session waits for another's lock. */
    void awaitLockWait() {
        await().atMost(Duration.ofSeconds(8)).pollInterval(Duration.ofMillis(25)).until(() ->
                (Long) owner.fetchValue("select count(*) from pg_stat_activity where wait_event_type = 'Lock'") > 0);
    }

    Callable<Object> post(String key) {
        return () -> callAs(teller(A), () -> tx.execute(s -> ledger.post(posting(key, "002", "10"))));
    }

    void assertHeld(Future<?> posting) {
        assertThatThrownBy(() -> posting.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(PostingsHeldException.class);
    }

    // R5

    @Test
    void aPostingDuringEodIsRefusedAndLeavesNothing() {
        hold(A);

        assertThatThrownBy(() -> post("k1").call()).isInstanceOf(PostingsHeldException.class);

        assertThat(journals(A)).isZero();
        deposit(B, "k1", "002", "10");
        assertThat(journals(B)).isOne();
    }

    @Test
    void aCallerThatCatchesTheRefusalStillCannotCommitItsOwnChange() {
        hold(A);

        assertThatThrownBy(() -> callAs(teller(A), () -> tx.execute(s -> {
            // Stands for the caller's subledger change: any row that the application may write.
            dsl.execute("insert into branch (code, name) values ('009', 'Uji')");
            try {
                ledger.post(posting("k1", "002", "10"));
            } catch (PostingsHeldException e) {
                // swallowed on purpose
            }
            return null;
        }))).isInstanceOf(UnexpectedRollbackException.class);
        assertThat(owner.fetchValue("select count(*) from branch where tenant_id = ? and code = '009'", A)).isEqualTo(0L);
        assertThat(journals(A)).isZero();
    }

    @Test
    void aRetryOfAJournalAlreadyPostedIsAnsweredDuringEod() throws Exception {
        post("k1").call();
        hold(A);

        assertThat(post("k1").call()).hasFieldOrPropertyWithValue("alreadyPosted", true);
        assertThat(journals(A)).isOne();
    }

    @Test
    void eodItselfPostsOnTheClosingDateAndOnlyWhileItRuns() {
        Runnable systemPosting = () -> tenantScope.runAsSystem(A, SystemActor.EOD,
                () -> tx.execute(s -> ledger.post(posting("eod-1", "002", "10"))));

        assertThatThrownBy(systemPosting::run).isInstanceOf(PostingRejectedException.class);
        assertThat(journals(A)).isZero();

        hold(A);
        systemPosting.run();

        var journal = owner.fetchSingle("select * from journal where tenant_id = ?", A);
        assertThat(journal.get("business_date", LocalDate.class)).isEqualTo(FRIDAY);
        assertThat(journal.get("posted_by")).isEqualTo("EOD");
        assertThat(journal.get("posted_by_kind")).isEqualTo("SYSTEM");
    }

    /** Issue #20, R12. */
    @Test
    void aReversalWaitsForEodToEnd() throws Exception {
        long number = deposit(A, "k1", "002", "10");
        long other = deposit(A, "k2", "002", "5");
        long request = askedToReverse(A, number);
        hold(A);

        askedToReverse(A, other);
        approve(hq2(A), request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("POSTINGS_HELD"));
        assertThat(journals(A)).isEqualTo(2);
        assertThat(testProduct.balances.get(A)).containsEntry("002", Money.of(15));
        assertThat(owner.fetchValue("select status from approval_request where id = ?", request)).isEqualTo("PENDING");

        owner.execute("update business_date set eod_running = false where tenant_id = ?", A);
        assertClosed(close(A, FRIDAY, MONDAY), A, FRIDAY, MONDAY);
        approve(hq2(A), request).andExpect(status().isOk());

        var reversal = owner.fetchSingle("select * from journal where tenant_id = ? and reverses = ?", A, number);
        assertThat(reversal.get("business_date", LocalDate.class)).isEqualTo(MONDAY);
    }

    // R6

    @Test
    void aRunWaitsForAPostingInProgressAndCountsIt() throws Exception {
        var posted = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        var posting = pool.submit(() -> callAs(teller(A), () -> tx.execute(s -> {
            var journal = ledger.post(posting("k1", "002", "10"));
            posted.countDown();
            awaitLatch(commit);
            return journal;
        })));
        awaitLatch(posted);
        testProduct.add(A, "002", Money.of(10));
        long request = asked(A, FRIDAY, MONDAY);
        var approval = pool.submit(() -> approve(hq2(A), request).andExpect(status().isOk()));

        awaitLockWait();
        assertThat(held(A)).isFalse();
        commit.countDown();

        posting.get(10, TimeUnit.SECONDS);
        approval.get(10, TimeUnit.SECONDS);
        assertClosed(awaitEnd(latestRun(A).get("id", Long.class)), A, FRIDAY, MONDAY);
        assertThat(snapshot(A, FRIDAY)).containsKey("230.01 002");
    }

    @Test
    void aStartGivesUpWhenAPostingTakesTooLong() throws Exception {
        long request = asked(A, FRIDAY, MONDAY);
        callAs(teller(A), () -> tx.execute(s -> {
            ledger.post(posting("k1", "002", "10"));
            try {
                pool.submit(() -> approve(hq2(A), request).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.code").value("POSTINGS_IN_PROGRESS"))).get(20, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            return null;
        }));

        assertThat(held(A)).isFalse();
        assertThat(owner.fetchValue("select count(*) from eod_run where tenant_id = ?", A)).isEqualTo(0L);
        assertThat(owner.fetchValue("select status from approval_request where id = ?", request)).isEqualTo("PENDING");
    }

    @Test
    void aPostingThatWaitedWhileEodStartedIsRefused() throws Exception {
        post("k0").call();
        var late = new Object() {
            Future<Object> posting;
        };
        owner.transaction(start -> {
            start.dsl().execute("select 1 from journal_counter where tenant_id = ? for update", A);
            late.posting = pool.submit(post("k1"));
            awaitLockWait();
            start.dsl().execute("update business_date set eod_running = true where tenant_id = ?", A);
        });

        assertHeld(late.posting);
        assertThat(journals(A)).isOne();
    }

    @Test
    void aPostingThatReadTheDateBeforeAWholeRunIsRefusedAfterIt() throws Exception {
        post("k0").call();
        var late = new Object() {
            Future<Object> posting;
        };
        owner.transaction(run -> {
            run.dsl().execute("select 1 from journal_counter where tenant_id = ? for update", A);
            late.posting = pool.submit(post("k1"));
            awaitLockWait();
            run.dsl().execute("update business_date set business_date = ? where tenant_id = ?", MONDAY, A);
        });

        assertHeld(late.posting);
        post("k1").call();
        assertThat(owner.fetchSingle("select business_date from journal where tenant_id = ? and idempotency_key = 'k1'", A)
                .get(0, LocalDate.class)).isEqualTo(MONDAY);
    }

    static void awaitLatch(CountDownLatch latch) {
        try {
            assertThat(latch.await(15, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
