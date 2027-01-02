package id.cbs.syariah.eod;

import id.cbs.syariah.security.SystemActor;
import id.cbs.syariah.security.TenantScope;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.stereotype.Component;

/**
 * Carries out started runs, each on a thread of its own, so that no tenant waits for another. The thread
 * acts as {@link SystemActor#EOD} for the run's tenant, and holds the run's lock until it is done.
 */
@Component
class EodLauncher {

    private static final Logger log = LoggerFactory.getLogger(EodLauncher.class);

    /** What the thread needs to know; the tenant comes from the approval that started the run. */
    record Work(String tenantId, long runId, LocalDate nextBusinessDate, long approvalRequestId) {}

    private final JobOperator jobOperator;
    private final Job eodJob;
    private final EodSteps steps;
    private final TenantScope tenantScope;

    EodLauncher(JobOperator jobOperator, Job eodJob, EodSteps steps, TenantScope tenantScope) {
        this.jobOperator = jobOperator;
        this.eodJob = eodJob;
        this.steps = steps;
        this.tenantScope = tenantScope;
    }

    void launch(Work work, RunLock.Held lock) {
        Thread.ofVirtual().name("eod-run-" + work.runId()).start(() -> {
            try (lock) {
                tenantScope.runAsSystem(work.tenantId(), SystemActor.EOD, () -> run(work));
            } catch (RuntimeException e) {
                // The run stays as it is and shows as interrupted once the lock is gone; HQ runs the date again.
                log.error("EOD run {} could not be finished", work.runId(), e);
            }
        });
    }

    /** Every run is a new job, so it starts at the first step, whatever an earlier run of the date did. */
    void run(Work work) {
        EodStepFailedException failure;
        try {
            var execution = jobOperator.start(eodJob, new JobParametersBuilder()
                    .addLong(EodJobConfig.RUN_ID, work.runId())
                    .addLocalDate(EodJobConfig.NEXT_BUSINESS_DATE, work.nextBusinessDate(), false)
                    .addLong(EodJobConfig.APPROVAL_REQUEST_ID, work.approvalRequestId(), false)
                    .toJobParameters());
            failure = execution.getAllFailureExceptions().stream()
                    .filter(EodStepFailedException.class::isInstance)
                    .map(EodStepFailedException.class::cast)
                    .findFirst()
                    .orElseGet(EodLauncher::stepFailed);
        } catch (Exception e) {
            log.error("The job of EOD run {} failed", work.runId(), e);
            failure = stepFailed();
        }
        // Does nothing when the run completed.
        steps.fail(work.runId(), work.approvalRequestId(), failure);
    }

    private static EodStepFailedException stepFailed() {
        return new EodStepFailedException(EodStepFailedException.STEP_FAILED, List.of());
    }
}
