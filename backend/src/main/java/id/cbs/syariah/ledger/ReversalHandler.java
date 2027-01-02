package id.cbs.syariah.ledger;

import id.cbs.syariah.approval.ApprovalConflictException;
import id.cbs.syariah.approval.ApprovalHandler;
import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.audit.AuditableAction;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import java.time.Clock;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Reverses the journal when ACCOUNTING or HQ approves. The checker is named as who posted the reversal. */
@Component
class ReversalHandler implements ApprovalHandler {

    static final String KIND = "JOURNAL_REVERSAL";
    static final String REASON = "reason";

    private final Reversals reversals;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    ReversalHandler(Reversals reversals, ApplicationEventPublisher events, Clock clock) {
        this.reversals = reversals;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    public boolean mayCheck(StaffUser staff) {
        return mayReverse(staff);
    }

    /** ACCOUNTING acts on every branch's journals, as HQ does (issue #20, C1). */
    static boolean mayReverse(StaffUser staff) {
        return staff.hasRole(StaffRole.ACCOUNTING) || staff.hasRole(StaffRole.HQ);
    }

    @Override
    public void apply(ApprovalRequest request, StaffUser checker) {
        long number = Long.parseLong(request.subjectId());
        Reversals.PostedReversal reversal;
        try {
            reversal = reversals.reverse(number, checker.username());
        } catch (ReversalConflictException e) {
            throw new ApprovalConflictException(e.reason().name(), e.getMessage());
        } catch (ReversalRefusedException e) {
            throw new ApprovalConflictException(e.code(), e.getMessage());
        }
        events.publishEvent(new AuditableAction("JOURNAL_REVERSED", JournalInquiry.SUBJECT_TYPE, request.subjectId(),
                checker.tenantId(), checker.username(), checker.branchCode(), reversal.businessDate(), clock.instant(), null,
                Map.of("number", number, "reversedBy", reversal.number(), REASON, request.after().get(REASON)), request.id()));
    }
}
