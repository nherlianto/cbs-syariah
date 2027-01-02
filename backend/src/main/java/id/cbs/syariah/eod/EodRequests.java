package id.cbs.syariah.eod;

import id.cbs.syariah.approval.Approvals;
import id.cbs.syariah.approval.NewApprovalRequest;
import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.security.StaffUser;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What HQ does with EOD: ask for a run, and look at the runs there were. */
@Service
class EodRequests {

    static final String KIND = "EOD_RUN";
    static final String BUSINESS_DATE = "businessDate";
    static final String NEXT_BUSINESS_DATE = "nextBusinessDate";

    private final ClosingDay closingDay;
    private final EodStartCheck startCheck;
    private final EodRuns runs;
    private final RunLock runLock;
    private final Approvals approvals;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    EodRequests(ClosingDay closingDay, EodStartCheck startCheck, EodRuns runs, RunLock runLock, Approvals approvals,
            ApplicationEventPublisher events, Clock clock) {
        this.closingDay = closingDay;
        this.startCheck = startCheck;
        this.runs = runs;
        this.runLock = runLock;
        this.approvals = approvals;
        this.events = events;
        this.clock = clock;
    }

    /** Makes the Approval Request and returns its id. Nothing starts until another HQ staff member approves it. */
    @Transactional
    long request(LocalDate businessDate, LocalDate nextBusinessDate, StaffUser maker) {
        startCheck.check(closingDay::current, businessDate, nextBusinessDate);
        return approvals.request(new NewApprovalRequest(KIND, "BUSINESS_DATE", businessDate.toString(), null,
                Map.of(BUSINESS_DATE, businessDate.toString()),
                Map.of(BUSINESS_DATE, businessDate.toString(), NEXT_BUSINESS_DATE, nextBusinessDate.toString())), maker);
    }

    /** Not read-only: the view is audited in this transaction. */
    @Transactional
    EodOverview overview(StaffUser actor) {
        var businessDate = closingDay.current().date();
        var overview = new EodOverview(businessDate, runs.findLatest().map(this::asItIs).orElse(null));
        audit("EOD_VIEWED", actor, businessDate, Map.of());
        return overview;
    }

    @Transactional
    EodRunPage list(int page, int size, StaffUser actor) {
        var businessDate = closingDay.current().date();
        var found = runs.findPage(page, size);
        var criteria = new LinkedHashMap<String, Object>();
        criteria.put("page", page);
        criteria.put("size", size);
        audit("EOD_RUN_LISTED", actor, businessDate, criteria);
        return new EodRunPage(found.content().stream().map(this::asItIs).toList(), page, size, found.totalElements());
    }

    /** The run with its real status: one that nobody works on any more is interrupted. */
    private EodRun asItIs(EodRun run) {
        if (run.status() != EodStatus.RUNNING || runLock.isHeld(run.id())) {
            return run;
        }
        // A run ends before it lets go of its lock, so this one may have ended since it was read.
        var now = runs.find(run.id());
        return now.status() == EodStatus.RUNNING ? now.interrupted() : now;
    }

    private void audit(String action, StaffUser actor, LocalDate businessDate, Map<String, Object> criteria) {
        events.publishEvent(new AuditableAction(action, EodSteps.SUBJECT_TYPE, null, actor.tenantId(), actor.username(),
                actor.branchCode(), businessDate, clock.instant(), null, criteria, null));
    }
}
