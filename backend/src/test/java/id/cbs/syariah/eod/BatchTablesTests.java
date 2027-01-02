package id.cbs.syariah.eod;

import static org.assertj.core.api.Assertions.assertThat;

import id.cbs.syariah.shared.Money;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.batch.autoconfigure.JobLauncherApplicationRunner;
import org.springframework.context.ApplicationContext;

/** Issue #21, C4: Spring Batch's tables are shared by all tenants, so they must say nothing about any. */
class BatchTablesTests extends EodTest {

    @Autowired
    ApplicationContext context;

    @Test
    void noJobStartsWithTheApplication() {
        assertThat(context.getBeansOfType(JobLauncherApplicationRunner.class)).isEmpty();
    }

    /** C4: Spring Batch stores an exception's text and stack trace, so none may reach it. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void whatWentWrongInAStepNeverReachesBatchsTables(boolean anError) throws Exception {
        testProduct.whenAsked.put(A, () -> {
            var cause = new RuntimeException("Penyebab Rahasia");
            if (anError) {
                throw new AssertionError("Saldo 987654321 milik Nasabah Rahasia", cause);
            }
            throw new IllegalStateException("Saldo 987654321 milik Nasabah Rahasia", cause);
        });

        assertThat(close(A, FRIDAY, MONDAY).get("failure_code")).isEqualTo("STEP_FAILED");

        assertThat(owner.fetchValue("select count(*) from batch.batch_step_execution where status = 'FAILED'")).isNotEqualTo(0L);
        for (var table : owner.fetch("select tablename from pg_tables where schemaname = 'batch'").getValues(0, String.class)) {
            assertThat(owner.fetch("select * from batch." + table).formatCSV()).as(table)
                    .doesNotContain("987654321", "Rahasia", "IllegalStateException", "AssertionError", "TABUNGAN");
        }
        assertThat(owner.fetch("select distinct parameter_name from batch.batch_job_execution_params").getValues(0, String.class))
                .containsExactlyInAnyOrder("runId", "nextBusinessDate", "approvalRequestId");
    }

    @Test
    void batchKeepsNoAmountsOfAMismatch() throws Exception {
        testProduct.add(A, "002", Money.of("424242.42"));

        assertThat(close(A, FRIDAY, MONDAY).get("failure_code")).isEqualTo("CONTROL_ACCOUNT_MISMATCH");

        for (var table : List.of("batch_step_execution", "batch_job_execution", "batch_step_execution_context", "batch_job_execution_context")) {
            assertThat(owner.fetch("select * from batch." + table).formatCSV()).as(table)
                    .doesNotContain("424242");
        }
    }
}
