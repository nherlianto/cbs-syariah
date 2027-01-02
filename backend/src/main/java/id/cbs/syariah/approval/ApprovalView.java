package id.cbs.syariah.approval;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

/**
 * An Approval Request as the API shows it.
 *
 * @param lastDecisionDate the last business date on which it can be decided
 * @param decidedBy who approved, rejected or withdrew it; nobody decides an expiry
 * @param lastError a code for the last approval attempt that another system's failure stopped
 */
record ApprovalView(
        long id,
        String kind,
        String subjectType,
        String subjectId,
        String maker,
        Map<String, Object> before,
        Map<String, Object> after,
        ApprovalStatus status,
        Instant madeAt,
        LocalDate businessDate,
        LocalDate lastDecisionDate,
        String decidedBy,
        Instant decidedAt,
        String reason,
        String lastError,
        Instant lastErrorAt) {

    static ApprovalView of(StoredRequest r) {
        return new ApprovalView(r.id(), r.kind(), r.subjectType(), r.subjectId(), r.maker(), r.before(), r.after(),
                r.status(), r.madeAt(), r.businessDate(), r.lastDecisionDate(), r.decidedBy(), r.decidedAt(), r.reason(),
                r.lastError(), r.lastErrorAt());
    }

    /** Leaves out the values and the subject, which may be customer data. */
    @Override
    public String toString() {
        return "ApprovalView[id=" + id + ", kind=" + kind + "]";
    }
}
