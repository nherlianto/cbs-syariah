package id.cbs.syariah.eod;

import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.batch.infrastructure.support.transaction.ResourcelessTransactionManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The EOD job. The transactions are in {@link EodSteps}; around them Batch gets a manager that does nothing,
 * so that an error, even on commit, never reaches Batch with its text (issue #21, C4).
 */
@Configuration(proxyBeanMethods = false)
class EodJobConfig {

    static final String RUN_ID = "runId";
    static final String NEXT_BUSINESS_DATE = "nextBusinessDate";
    static final String APPROVAL_REQUEST_ID = "approvalRequestId";

    private interface Work {
        void run(JobParameters parameters);
    }

    @Bean
    Job eodJob(JobRepository jobRepository, EodSteps steps) {
        return new JobBuilder("eod", jobRepository)
                .start(step("snapshot", jobRepository, p -> steps.writeSnapshot(p.getLong(RUN_ID))))
                .next(step("controlAccounts", jobRepository, p -> steps.compareControlAccounts(p.getLong(RUN_ID))))
                .next(step("advance", jobRepository, p -> steps.advance(p.getLong(RUN_ID),
                        p.getLocalDate(NEXT_BUSINESS_DATE), p.getLong(APPROVAL_REQUEST_ID))))
                .build();
    }

    private static Step step(String name, JobRepository jobRepository, Work work) {
        return new StepBuilder(name, jobRepository)
                .tasklet((contribution, context) -> {
                    work.run(context.getStepContext().getStepExecution().getJobParameters());
                    return RepeatStatus.FINISHED;
                }, new ResourcelessTransactionManager())
                .build();
    }
}
