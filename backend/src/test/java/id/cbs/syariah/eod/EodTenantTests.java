package id.cbs.syariah.eod;

import static id.cbs.syariah.security.TestStaff.callAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import id.cbs.syariah.approval.ApprovalSweep;
import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.ledger.DayClosing;
import id.cbs.syariah.ledger.GlBalances;
import id.cbs.syariah.security.SystemActor;
import id.cbs.syariah.shared.Money;
import java.util.List;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

/** Issue #21, R20 and C4: one tenant's EOD is invisible to another, and Batch's shared tables say nothing about either. */
class EodTenantTests extends EodTest {

    @Autowired
    DSLContext dsl;

    @Autowired
    ClosingDay closingDay;

    @Autowired
    DayClosing dayClosing;

    @Autowired
    GlBalances balances;

    @Autowired
    ApprovalSweep sweep;

    @Test
    void anotherTenantSeesNothing() throws Exception {
        deposit(A, "k1", "002", "100");
        close(A, FRIDAY, MONDAY);

        fetch(hq1(B), "/api/eod").andExpect(jsonPath("$.businessDate").value("2020-01-03"))
                .andExpect(jsonPath("$.latestRun").isEmpty());
        fetch(hq1(B), "/api/eod/runs").andExpect(jsonPath("$.totalElements").value(0));
        assertThat(callAs(hq1(B), balances::current)).isEmpty();
        for (var table : List.of("eod_run", "gl_balance_snapshot")) {
            int visible = callAs(hq1(B), () -> tx.execute(s -> dsl.fetchCount(DSL.table(table))));
            assertThat(visible).as(table).isZero();
        }
        int controlAccounts = callAs(hq1(B), () -> tx.execute(s -> dsl.fetchCount(DSL.table("control_account"),
                DSL.field("tenant_id").eq(A))));
        assertThat(controlAccounts).isZero();
    }

    @Test
    void anotherTenantCannotWriteItsRows() {
        for (var sql : List.of(
                "insert into eod_run (tenant_id, business_date, next_business_date, status, started_at, approval_request_id)"
                        + " values ('ujea', date '2020-01-03', date '2020-01-06', 'RUNNING', now(), 1)",
                "insert into gl_balance_snapshot (tenant_id, business_date, gl_account_code, branch_code, balance)"
                        + " values ('ujea', date '2020-01-03', '210.01', '002', 1)")) {
            assertThatThrownBy(() -> callAs(hq1(B), () -> tx.execute(s -> dsl.execute(sql)))).as(sql)
                    .isInstanceOf(DataAccessException.class);
        }
        int moved = callAs(hq1(B), () -> tx.execute(s ->
                dsl.execute("update business_date set eod_running = true where tenant_id = 'ujea'")));
        assertThat(moved).isZero();
        assertThat(held(A)).isFalse();
    }

    @Test
    void withoutATenantEveryModuleApiFails() {
        List<Runnable> calls = List.of(closingDay::current, closingDay::lock, closingDay::hold, closingDay::release,
                () -> closingDay.advance(MONDAY), balances::current, dayClosing::awaitPostings, dayClosing::writeSnapshot,
                dayClosing::compareControlAccounts, () -> sweep.expireOverdue(SystemActor.EOD));
        for (int i = 0; i < calls.size(); i++) {
            var call = calls.get(i);
            assertThatThrownBy(() -> tx.executeWithoutResult(s -> call.run())).as("call %s", i)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");
        }
    }

    @Test
    void theBusinessDateOnlyMovesForward() {
        for (var date : List.of(FRIDAY, FRIDAY.minusDays(1))) {
            assertThatThrownBy(() -> callAs(hq1(A), () -> tx.execute(s -> {
                closingDay.advance(date);
                return null;
            }))).isInstanceOf(IllegalStateException.class);
        }
        assertThat(businessDate(A)).isEqualTo(FRIDAY);
    }

    /** C4: Spring Batch stores an exception's text and stack trace, so none may reach it. */
    @Test
    void whatWentWrongInAStepNeverReachesBatchsTables() throws Exception {
        wadiah.whenAsked.put(A, () -> {
            throw new IllegalStateException("Saldo 987654321 milik Nasabah Rahasia", new RuntimeException("Penyebab Rahasia"));
        });

        assertThat(close(A, FRIDAY, MONDAY).get("failure_code")).isEqualTo("STEP_FAILED");

        assertThat(owner.fetchValue("select count(*) from batch.batch_step_execution where status = 'FAILED'")).isNotEqualTo(0L);
        for (var table : owner.fetch("select tablename from pg_tables where schemaname = 'batch'").getValues(0, String.class)) {
            assertThat(owner.fetch("select * from batch." + table).formatCSV()).as(table)
                    .doesNotContain("987654321", "Rahasia", "IllegalStateException", "TABUNGAN");
        }
        assertThat(owner.fetch("select distinct parameter_name from batch.batch_job_execution_params").getValues(0, String.class))
                .containsExactlyInAnyOrder("runId", "nextBusinessDate", "approvalRequestId");
    }

    @Test
    void batchKeepsNoAmountsOfAMismatch() throws Exception {
        wadiah.add(A, "002", Money.of("424242.42"));

        close(A, FRIDAY, MONDAY);

        for (var table : List.of("batch_step_execution", "batch_job_execution", "batch_step_execution_context", "batch_job_execution_context")) {
            assertThat(owner.fetch("select * from batch." + table).formatCSV()).as(table)
                    .doesNotContain("424242");
        }
    }
}
