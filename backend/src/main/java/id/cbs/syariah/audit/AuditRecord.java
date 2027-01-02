package id.cbs.syariah.audit;

import com.fasterxml.jackson.annotation.JsonRawValue;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One saved {@link AuditableAction}, as {@code GET /api/audit} returns it.
 *
 * @param actorKind {@code STAFF}, {@code PLATFORM_OPERATOR} or {@code SYSTEM}
 * @param before the stored JSON object, returned as JSON rather than as a string
 * @param after the stored JSON object, returned as JSON rather than as a string
 */
record AuditRecord(
        long id,
        String tenantId,
        String username,
        String actorKind,
        String branchCode,
        LocalDate businessDate,
        Instant occurredAt,
        String action,
        String subjectType,
        String subjectId,
        @JsonRawValue String before,
        @JsonRawValue String after,
        Long approvalRequestId) {
    /** Leaves out the values and the subject, which may be customer data. */
    @Override
    public String toString() {
        return "AuditRecord[id=" + id + ", action=" + action + "]";
    }
}
