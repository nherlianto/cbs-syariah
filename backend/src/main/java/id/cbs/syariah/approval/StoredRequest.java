package id.cbs.syariah.approval;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

/** A row of {@code approval_request}. */
record StoredRequest(
        long id,
        String kind,
        String subjectType,
        String subjectId,
        String aboutUsername,
        String branchCode,
        String maker,
        Map<String, Object> before,
        Map<String, Object> after,
        Instant madeAt,
        LocalDate businessDate,
        LocalDate lastDecisionDate,
        ApprovalStatus status,
        String decidedBy,
        Instant decidedAt,
        String reason,
        String lastError,
        Instant lastErrorAt) {

    boolean isPending() {
        return status == ApprovalStatus.PENDING;
    }

    /** Past its last day, whether or not it has been marked Expired yet. */
    boolean isOverdue(LocalDate businessDate) {
        return businessDate.isAfter(lastDecisionDate);
    }

    ApprovalRequest forHandler() {
        return new ApprovalRequest(id, kind, subjectType, subjectId, branchCode, maker, before, after);
    }

    /** Leaves out the values and the subject, which may be customer data. */
    @Override
    public String toString() {
        return "StoredRequest[id=" + id + ", kind=" + kind + "]";
    }
}
