package id.cbs.syariah.audit;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * An action to be written to the audit log, published as an application event by the module
 * that performed it.
 *
 * @param action what happened, e.g. {@code STAFF_MEMBER_CREATED}
 * @param subjectType the kind of record acted on, e.g. {@code STAFF_MEMBER}
 * @param subjectId the record's id, or {@code null} for actions on many records such as a listing
 * @param tenantId the tenant the staff member who acted belongs to
 * @param username the staff member who acted
 * @param branchCode that staff member's branch
 * @param businessDate that tenant's business date when it happened
 * @param occurredAt the wall-clock time when it happened
 */
public record AuditableAction(
        String action,
        String subjectType,
        String subjectId,
        String tenantId,
        String username,
        String branchCode,
        LocalDate businessDate,
        Instant occurredAt) {

    public AuditableAction {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(subjectType, "subjectType");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(branchCode, "branchCode");
        Objects.requireNonNull(businessDate, "businessDate");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
