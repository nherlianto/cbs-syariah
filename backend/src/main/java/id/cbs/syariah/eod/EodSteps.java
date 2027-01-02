package id.cbs.syariah.eod;

import id.cbs.syariah.approval.ApprovalSweep;
import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.ledger.DayClosing;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.security.SystemActor;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The steps of a run, each in one transaction. Each first makes sure that the run is still the one at
 * work, so that a run which was given up for dead and replaced changes nothing. Every step can be repeated.
 */
@Component
class EodSteps {

    static final String SUBJECT_TYPE = "EOD_RUN";

    private static final Logger log = LoggerFactory.getLogger(EodSteps.class);

    private final TransactionTemplate transaction;
    private final EodRuns runs;
    private final DayClosing ledger;
    private final ClosingDay closingDay;
    private final ApprovalSweep approvals;
    private final CurrentTenant currentTenant;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    EodSteps(TransactionTemplate transaction, EodRuns runs, DayClosing ledger, ClosingDay closingDay, ApprovalSweep approvals,
            CurrentTenant currentTenant, ApplicationEventPublisher events, Clock clock) {
        this.transaction = transaction;
        this.runs = runs;
        this.ledger = ledger;
        this.closingDay = closingDay;
        this.approvals = approvals;
        this.currentTenant = currentTenant;
        this.events = events;
        this.clock = clock;
    }

    void writeSnapshot(long runId) {
        step(runId, () -> {
            requireRunning(runId);
            ledger.writeSnapshot();
        });
    }

    void compareControlAccounts(long runId) {
        step(runId, () -> {
            requireRunning(runId);
            var mismatches = ledger.compareControlAccounts().stream().map(Mismatch::of).toList();
            if (!mismatches.isEmpty()) {
                throw new EodStepFailedException(EodStepFailedException.CONTROL_ACCOUNT_MISMATCH, mismatches);
            }
        });
    }

    /** Opens the next date and everything that goes with it, all in one transaction. */
    void advance(long runId, LocalDate nextBusinessDate, long approvalRequestId) {
        step(runId, () -> {
            // The day before the run, as when a run starts.
            var closed = closingDay.lock().date();
            requireRunning(runId);
            closingDay.advance(nextBusinessDate);
            approvals.expireOverdue(SystemActor.EOD);
            runs.end(runId, EodStatus.COMPLETED, clock.instant(), null, List.of());
            audit("EOD_COMPLETED", runId, closed, Map.of(EodRequests.NEXT_BUSINESS_DATE, nextBusinessDate), approvalRequestId);
        });
    }

    /** Ends the run as failed and lets postings through again, on the same date (issue #21, C3). */
    void fail(long runId, long approvalRequestId, EodStepFailedException failure) {
        transaction.executeWithoutResult(s -> {
            var day = closingDay.lock();
            if (!runs.lockIfRunning(runId)) {
                return;
            }
            closingDay.release();
            runs.end(runId, EodStatus.FAILED, clock.instant(), failure.code(), failure.mismatches());
            audit("EOD_FAILED", runId, day.date(), Map.of("failureCode", failure.code()), approvalRequestId);
        });
    }

    private void requireRunning(long runId) {
        if (!runs.lockIfRunning(runId)) {
            throw new IllegalStateException("EOD run " + runId + " was replaced");
        }
    }

    /** Whatever goes wrong, the commit included, leaves here as a code alone. The cause is only logged. */
    private void step(long runId, Runnable work) {
        try {
            transaction.executeWithoutResult(s -> work.run());
        } catch (EodStepFailedException e) {
            throw e;
        } catch (Throwable e) {
            // An Error too: Batch would store its message.
            log.error("A step of EOD run {} failed", runId, e);
            throw new EodStepFailedException(EodStepFailedException.STEP_FAILED, List.of());
        }
    }

    private void audit(String action, long runId, LocalDate businessDate, Map<String, Object> after, long approvalRequestId) {
        events.publishEvent(AuditableAction.bySystem(SystemActor.EOD, action, SUBJECT_TYPE, String.valueOf(runId),
                currentTenant.require(), businessDate, clock.instant(), after, approvalRequestId));
    }
}
