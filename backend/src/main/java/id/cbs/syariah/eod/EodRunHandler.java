package id.cbs.syariah.eod;

import id.cbs.syariah.approval.ApprovalConflictException;
import id.cbs.syariah.approval.ApprovalHandler;
import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.ledger.DayClosing;
import id.cbs.syariah.ledger.PostingsInProgressException;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Starts the run that HQ approved. Holding postings and the run itself commit together with the approval,
 * and the steps begin on another thread after that.
 */
@Component
class EodRunHandler implements ApprovalHandler {

    private final EodStartCheck startCheck;
    private final EodRuns runs;
    private final RunLock runLock;
    private final EodLauncher launcher;
    private final ClosingDay closingDay;
    private final DayClosing ledger;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    EodRunHandler(EodStartCheck startCheck, EodRuns runs, RunLock runLock, EodLauncher launcher, ClosingDay closingDay,
            DayClosing ledger, ApplicationEventPublisher events, Clock clock) {
        this.startCheck = startCheck;
        this.runs = runs;
        this.runLock = runLock;
        this.launcher = launcher;
        this.closingDay = closingDay;
        this.ledger = ledger;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public String kind() {
        return EodRequests.KIND;
    }

    @Override
    public boolean mayCheck(StaffUser staff) {
        return staff.hasRole(StaffRole.HQ);
    }

    @Override
    public void apply(ApprovalRequest request, StaffUser checker) {
        var businessDate = LocalDate.parse((String) request.after().get(EodRequests.BUSINESS_DATE));
        var nextBusinessDate = LocalDate.parse((String) request.after().get(EodRequests.NEXT_BUSINESS_DATE));
        try {
            // The counter first and then the day, the order in which a posting uses them.
            ledger.awaitPostings();
            var day = closingDay.lock();
            startCheck.check(() -> day, businessDate, nextBusinessDate).ifPresent(replaced -> interrupt(replaced, checker));
        } catch (PostingsInProgressException e) {
            throw new ApprovalConflictException("POSTINGS_IN_PROGRESS", e.getMessage());
        } catch (PessimisticLockingFailureException e) {
            // The run's lock is gone, and yet one of its steps is still at work.
            throw new ApprovalConflictException(EodConflictException.Reason.EOD_ALREADY_RUNNING.name(), "EOD is still running");
        } catch (EodConflictException e) {
            throw new ApprovalConflictException(e.reason().name(), e.getMessage());
        }
        long id = runs.insert(businessDate, nextBusinessDate, request.id(), clock.instant());
        closingDay.hold();
        events.publishEvent(new AuditableAction("EOD_STARTED", EodSteps.SUBJECT_TYPE, String.valueOf(id), checker.tenantId(),
                checker.username(), checker.branchCode(), businessDate, clock.instant(), null,
                Map.of(EodRequests.BUSINESS_DATE, businessDate, EodRequests.NEXT_BUSINESS_DATE, nextBusinessDate), request.id()));
        startAfterCommit(checker.tenantId(), id, nextBusinessDate, request.id());
    }

    /** The lock is taken before the commit, so that the run is never seen without it. */
    private void startAfterCommit(String tenantId, long id, LocalDate nextBusinessDate, long approvalRequestId) {
        var lock = runLock.acquire(id);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    launcher.launch(new EodLauncher.Work(tenantId, id, nextBusinessDate, approvalRequestId), lock);
                } else {
                    lock.close();
                }
            }
        });
    }

    private void interrupt(EodRun run, StaffUser checker) {
        // Waits for a step that the run may still be in, after which it can change nothing more.
        if (!runs.lockIfRunning(run.id())) {
            throw new EodConflictException(EodConflictException.Reason.BUSINESS_DATE_CHANGED, "The EOD run has ended meanwhile");
        }
        runs.end(run.id(), EodStatus.INTERRUPTED, clock.instant(), null, List.of());
        events.publishEvent(new AuditableAction("EOD_INTERRUPTED", EodSteps.SUBJECT_TYPE, String.valueOf(run.id()),
                checker.tenantId(), checker.username(), checker.branchCode(), run.businessDate(), clock.instant(), null,
                Map.of("automatic", true), run.approvalRequestId()));
    }
}
