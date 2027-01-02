package id.cbs.syariah.eod;

import static id.cbs.syariah.security.TestStaff.callAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.approval.ApprovalConflictException;
import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.ledger.PostingsHeldException;
import id.cbs.syariah.security.SystemActor;
import id.cbs.syariah.security.TenantScope;
import id.cbs.syariah.shared.Money;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

/** Issue #21, R3, R4, R9 to R11, R13 and R18: what a run does, and what it leaves when it goes wrong. */
class EodRunIntegrationTests extends EodTest {

    @Autowired
    EodRunHandler handler;

    @Autowired
    EodSteps steps;

    @Autowired
    TenantScope tenantScope;

    @Autowired
    EodRuns runs;

    @Autowired
    ClosingDay closingDay;

    @Autowired
    DSLContext dsl;

    /** Lets a tenant's run stop in the middle of comparing the control accounts, until released. */
    CountDownLatch stopRunOf(String tenant, CountDownLatch reached) {
        var release = new CountDownLatch(1);
        testProduct.whenAsked.put(tenant, () -> {
            reached.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        return release;
    }

    long insertDeadRun(String tenant) {
        owner.execute("update business_date set eod_running = true where tenant_id = ?", tenant);
        return ((Number) owner.fetchValue("insert into eod_run (tenant_id, business_date, next_business_date, status, started_at,"
                + " approval_request_id) values (?, ?, ?, 'RUNNING', now(), 77) returning id", tenant, FRIDAY, MONDAY)).longValue();
    }

    // R3

    @Test
    void theApprovalTheRunAndTheHoldCommitTogether() throws Exception {
        var reached = new CountDownLatch(1);
        var release = stopRunOf(A, reached);

        long request = asked(A, FRIDAY, MONDAY);
        approve(hq2(A), request).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));

        // The approval has answered while the run is still at work.
        assertThat(reached.await(20, TimeUnit.SECONDS)).isTrue();
        var run = latestRun(A);
        assertThat(run.get("status")).isEqualTo("RUNNING");
        assertThat(run.get("approval_request_id")).isEqualTo(request);
        assertThat(held(A)).isTrue();
        fetch(hq1(A), "/api/eod").andExpect(jsonPath("$.latestRun.status").value("RUNNING"));
        release.countDown();
        assertClosed(awaitEnd(run.get("id", Long.class)), A, FRIDAY, MONDAY);
    }

    @Test
    void aStartThatRollsBackLeavesNothingBehind() {
        var request = new ApprovalRequest(1, "EOD_RUN", "BUSINESS_DATE", "2020-01-03", null, A + ".hq1", Map.of(),
                Map.of("businessDate", "2020-01-03", "nextBusinessDate", "2020-01-06"));

        assertThatThrownBy(() -> callAs(hq2(A), () -> tx.execute(s -> {
            handler.apply(request, hq2(A));
            assertThat(locks()).isOne();
            throw new IllegalStateException("fails after starting");
        }))).hasMessage("fails after starting");

        await().atMost(Duration.ofSeconds(5)).until(() -> locks() == 0);
        assertThat(held(A)).isFalse();
        assertThat(owner.fetchValue("select count(*) from eod_run where tenant_id = ?", A)).isEqualTo(0L);
        assertThat(owner.fetchValue("select count(*) from audit_record")).isEqualTo(0L);
    }

    // R4

    @Test
    void twoStartsAtOnceGiveOneRun() throws Exception {
        long request = asked(A, FRIDAY, MONDAY);
        var second = new ApprovalRequest(2, "EOD_RUN", "BUSINESS_DATE", "2020-01-03", null, A + ".hq1", Map.of(),
                Map.of("businessDate", "2020-01-03", "nextBusinessDate", "2020-01-06"));
        var reached = new CountDownLatch(1);
        var release = stopRunOf(A, reached);
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var viaApi = pool.submit(() -> {
                gate.await();
                var answer = approve(hq2(A), request).andReturn().getResponse();
                if (answer.getStatus() != 200) {
                    assertThat(answer.getContentAsString()).contains("EOD_ALREADY_RUNNING");
                }
                return answer.getStatus() == 200;
            });
            var direct = pool.submit(() -> {
                gate.await();
                try {
                    callAs(hq2(A), () -> tx.execute(s -> {
                        handler.apply(second, hq2(A));
                        return null;
                    }));
                    return true;
                } catch (ApprovalConflictException e) {
                    assertThat(e).hasFieldOrPropertyWithValue("code", "EOD_ALREADY_RUNNING");
                    return false;
                }
            });
            gate.countDown();
            assertThat(List.of(viaApi.get(20, TimeUnit.SECONDS), direct.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        } finally {
            release.countDown();
        }
        assertThat(owner.fetchValue("select count(*) from eod_run where tenant_id = ?", A)).isEqualTo(1L);
        assertThat(awaitEnd(latestRun(A).get("id", Long.class)).get("status")).isEqualTo("COMPLETED");
    }

    @Test
    void oneTenantsRunNeitherWaitsForNorHoldsAnothers() throws Exception {
        var reached = new CountDownLatch(1);
        var release = stopRunOf(A, reached);
        long runA = start(A, FRIDAY, MONDAY);
        assertThat(reached.await(20, TimeUnit.SECONDS)).isTrue();

        deposit(B, "b1", "002", "10");
        assertClosed(close(B, FRIDAY, MONDAY), B, FRIDAY, MONDAY);

        assertThat(statusOf(runA)).isEqualTo("RUNNING");
        release.countDown();
        assertThat(awaitEnd(runA).get("status")).isEqualTo("COMPLETED");
    }

    @Test
    void whileARunWorksAnotherCannotBeAskedFor() throws Exception {
        var reached = new CountDownLatch(1);
        var release = stopRunOf(A, reached);
        long run = start(A, FRIDAY, MONDAY);
        assertThat(reached.await(20, TimeUnit.SECONDS)).isTrue();

        ask(hq1(A), FRIDAY, MONDAY).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EOD_ALREADY_RUNNING"));

        release.countDown();
        awaitEnd(run);
    }

    // R9: the advance, with the sweep

    long pendingUntil(LocalDate lastDecisionDate) {
        return ((Number) owner.fetchValue("insert into approval_request (tenant_id, kind, subject_type, subject_id, maker,"
                + " maker_branch_code, after, made_at, business_date, last_decision_date, status) values (?, 'STAFF_MEMBER_CREATE',"
                + " 'UJI', ?, 'x', '001', '{}', now(), date '2019-12-27', ?, 'PENDING') returning id",
                A, "uji-" + lastDecisionDate, lastDecisionDate)).longValue();
    }

    @Test
    void theNextDateOpensAndOverdueRequestsExpireWithIt() throws Exception {
        long overdue = pendingUntil(FRIDAY);
        long onTime = pendingUntil(MONDAY);

        var run = close(A, FRIDAY, MONDAY);

        assertClosed(run, A, FRIDAY, MONDAY);
        assertThat(run.get("ended_at")).isNotNull();
        assertThat(owner.fetchValue("select status from approval_request where id = ?", overdue)).isEqualTo("EXPIRED");
        assertThat(owner.fetchValue("select status from approval_request where id = ?", onTime)).isEqualTo("PENDING");
        var expiry = owner.fetchSingle("select * from audit_record where action = 'APPROVAL_REQUEST_EXPIRED'");
        assertThat(expiry.get("username")).isEqualTo("EOD");
        assertThat(expiry.get("actor_kind")).isEqualTo("SYSTEM");
        assertThat(expiry.get("branch_code")).isNull();
        assertThat(expiry.get("approval_request_id")).isEqualTo(overdue);
        assertThat(expiry.get("business_date", LocalDate.class)).isEqualTo(MONDAY);
    }

    @Test
    void whenTheSweepFailsTheDateStays() throws Exception {
        long overdue = pendingUntil(FRIDAY);
        owner.execute("create function uji_refuse() returns trigger language plpgsql as 'begin raise exception ''uji''; end'");
        owner.execute("create trigger uji_refuse before update on approval_request for each row when (new.status = 'EXPIRED')"
                + " execute function uji_refuse()");
        try {
            var run = close(A, FRIDAY, MONDAY);

            assertThat(run.get("status")).isEqualTo("FAILED");
            assertThat(run.get("failure_code")).isEqualTo("STEP_FAILED");
            assertThat(businessDate(A)).isEqualTo(FRIDAY);
            assertThat(held(A)).isFalse();
            assertThat(owner.fetchValue("select status from approval_request where id = ?", overdue)).isEqualTo("PENDING");
        } finally {
            owner.execute("drop trigger uji_refuse on approval_request");
            owner.execute("drop function uji_refuse()");
        }
        assertThat(close(A, FRIDAY, MONDAY).get("status")).isEqualTo("COMPLETED");
    }

    // R10

    @Test
    void afterAFailedRunPostingsResumeOnTheSameDate() throws Exception {
        deposit(A, "k1", "002", "100");
        testProduct.add(A, "002", Money.of(1));
        testProduct.add(A, "003", Money.of(2));

        var run = close(A, FRIDAY, MONDAY);

        assertThat(run.get("status")).isEqualTo("FAILED");
        assertThat(run.get("failure_code")).isEqualTo("CONTROL_ACCOUNT_MISMATCH");
        assertThat(run.get("mismatches").toString()).contains("\"002\"", "-101.00", "\"003\"", "-2.00");
        assertThat(businessDate(A)).isEqualTo(FRIDAY);
        assertThat(held(A)).isFalse();
        deposit(A, "k2", "002", "5");
        assertThat(owner.fetchSingle("select business_date from journal where tenant_id = ? and idempotency_key = 'k2'", A)
                .get(0, LocalDate.class)).isEqualTo(FRIDAY);
    }

    // R13

    @Test
    void aRunWhoseProcessDiedShowsAsInterruptedAndHoldsPostingsUntilItIsReplaced() throws Exception {
        deposit(A, "k0", "002", "25");
        long dead = insertDeadRun(A);

        fetch(hq1(A), "/api/eod").andExpect(jsonPath("$.latestRun.status").value("INTERRUPTED"));
        fetch(hq1(A), "/api/eod/runs").andExpect(jsonPath("$.content[0].status").value("INTERRUPTED"));
        assertThatThrownBy(() -> deposit(A, "k1", "002", "1")).isInstanceOf(PostingsHeldException.class);

        var run = close(A, FRIDAY, MONDAY);

        assertClosed(run, A, FRIDAY, MONDAY);
        assertThat(statusOf(dead)).isEqualTo("INTERRUPTED");
        assertThat(run(dead).get("ended_at")).isNotNull();
        var audit = owner.fetchSingle("select * from audit_record where action = 'EOD_INTERRUPTED'");
        assertThat(audit.get("subject_id")).isEqualTo(String.valueOf(dead));
        assertThat(audit.get("approval_request_id")).isEqualTo(77L);
        assertThat(audit.get("username")).isEqualTo(A + ".hq2");
    }

    @Test
    void aReplacedRunThatWakesUpChangesNothing() throws Exception {
        deposit(A, "k1", "002", "100");
        long old = insertDeadRun(A);
        close(A, FRIDAY, MONDAY);
        deposit(A, "k2", "002", "5");
        int audited = owner.fetchCount(DSL.table("audit_record"));

        tenantScope.runAsSystem(A, SystemActor.EOD, () -> {
            assertThatThrownBy(() -> steps.writeSnapshot(old)).hasFieldOrPropertyWithValue("code", "STEP_FAILED");
            // Were it to compare, this would be CONTROL_ACCOUNT_MISMATCH: Monday has no snapshot.
            assertThatThrownBy(() -> steps.compareControlAccounts(old)).hasFieldOrPropertyWithValue("code", "STEP_FAILED");
            assertThatThrownBy(() -> steps.advance(old, TUESDAY, 77)).hasFieldOrPropertyWithValue("code", "STEP_FAILED");
            owner.execute("update business_date set eod_running = true where tenant_id = ?", A);
            steps.fail(old, 77, new EodStepFailedException("STEP_FAILED", List.of()));
        });

        assertThat(held(A)).as("a replaced run must not release another run's hold").isTrue();
        assertThat(businessDate(A)).isEqualTo(MONDAY);
        assertThat(statusOf(old)).isEqualTo("INTERRUPTED");
        assertThat(snapshot(A, MONDAY)).isEmpty();
        assertThat(owner.fetchCount(DSL.table("audit_record"))).isEqualTo(audited);
    }

    @Test
    void aRunThatLosesItsLockWhileStillWorkingCannotBeReplacedInTheMiddleOfAStep() throws Exception {
        var reached = new CountDownLatch(1);
        var release = stopRunOf(A, reached);
        long run = start(A, FRIDAY, MONDAY);
        assertThat(reached.await(20, TimeUnit.SECONDS)).isTrue();
        owner.execute("select pg_terminate_backend(pid) from pg_stat_activity where application_name = 'cbs-syariah EOD run'");
        await().atMost(Duration.ofSeconds(10)).until(() -> locks() == 0);

        fetch(hq1(A), "/api/eod").andExpect(jsonPath("$.latestRun.status").value("INTERRUPTED"));
        approve(hq2(A), asked(A, FRIDAY, MONDAY)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EOD_ALREADY_RUNNING"));

        release.countDown();
        assertClosed(awaitEnd(run), A, FRIDAY, MONDAY);
    }

    /** A run that ends between reading its row and looking at its lock has ended, and was not interrupted. */
    @Test
    void aRunThatEndsWhileItIsLookedAtIsNotTakenForInterrupted() {
        long run = insertDeadRun(A);
        var endsNow = new RunLock(null, null) {
            @Override
            boolean isHeld(long id) {
                owner.execute("update eod_run set status = 'COMPLETED', ended_at = now() where id = ? and status = 'RUNNING'", id);
                owner.execute("update business_date set business_date = ?, eod_running = false where tenant_id = ?", MONDAY, A);
                return false;
            }
        };

        assertThatThrownBy(() -> callAs(hq1(A), () -> tx.execute(s ->
                new EodStartCheck(runs, endsNow).check(closingDay::current, FRIDAY, MONDAY))))
                .isInstanceOfSatisfying(EodConflictException.class,
                        e -> assertThat(e.reason()).isEqualTo(EodConflictException.Reason.BUSINESS_DATE_CHANGED));
        assertThat(statusOf(run)).isEqualTo("COMPLETED");
    }

    @Test
    void aRunThatEndsWhileItIsShownIsShownAsEnded() {
        insertDeadRun(A);
        var endsNow = new RunLock(null, null) {
            @Override
            boolean isHeld(long id) {
                owner.execute("update eod_run set status = 'COMPLETED', ended_at = now() where id = ? and status = 'RUNNING'", id);
                return false;
            }
        };
        var requests = new EodRequests(closingDay, null, runs, endsNow, null, event -> {}, Clock.systemUTC());

        EodOverview overview = callAs(hq1(A), () -> tx.execute(s -> requests.overview(hq1(A))));

        assertThat(overview.latestRun().status()).isEqualTo(EodStatus.COMPLETED);
    }

    @Test
    void theDatabaseKeepsEndedRunsAndControlAccountsAsTheyAre() throws Exception {
        long run = close(A, FRIDAY, MONDAY).get("id", Long.class);
        for (var sql : List.of(
                "update eod_run set status = 'FAILED', failure_code = 'X' where id = " + run,
                "update eod_run set business_date = date '2020-01-02'",
                "delete from eod_run",
                "update control_account set product = 'X'",
                "insert into control_account (product, gl_account_code) values ('X', '101.01')",
                "delete from control_account")) {
            assertThatThrownBy(() -> callAs(hq1(A), () -> tx.execute(s -> dsl.execute(sql)))).as(sql)
                    .isInstanceOf(DataAccessException.class);
        }
        assertThatThrownBy(() -> owner.execute("insert into eod_run (tenant_id, business_date, next_business_date, status,"
                + " started_at, ended_at, approval_request_id) values (?, ?, ?, 'COMPLETED', now(), now(), 1)", A, FRIDAY, MONDAY))
                .hasMessageContaining("eod_run_closed_once");
    }

    // R18

    @Test
    void aRunIsAuditedFromStartToEnd() throws Exception {
        testProduct.add(A, "002", Money.of(1));
        var failed = close(A, FRIDAY, MONDAY);
        testProduct.add(A, "002", Money.of(-1));
        var completed = close(A, FRIDAY, MONDAY);

        assertThat(owner.fetch("select * from audit_record where subject_type = 'EOD_RUN' order by id"))
                .extracting(r -> r.get("action"), r -> r.get("username"), r -> r.get("actor_kind"), r -> r.get("branch_code"),
                        r -> r.get("subject_id"), r -> r.get("approval_request_id"),
                        r -> r.get("business_date", LocalDate.class))
                .containsExactly(
                        tuple("EOD_STARTED", A + ".hq2", "STAFF", "001", "" + failed.get("id"), failed.get("approval_request_id"), FRIDAY),
                        tuple("EOD_FAILED", "EOD", "SYSTEM", null, "" + failed.get("id"), failed.get("approval_request_id"), FRIDAY),
                        tuple("EOD_STARTED", A + ".hq2", "STAFF", "001", "" + completed.get("id"), completed.get("approval_request_id"), FRIDAY),
                        tuple("EOD_COMPLETED", "EOD", "SYSTEM", null, "" + completed.get("id"), completed.get("approval_request_id"), FRIDAY));
    }
}
