package id.cbs.syariah.approval;

import java.util.Map;
import java.util.Objects;

/**
 * A change a maker asks for.
 *
 * <p>{@code before} and {@code after} are stored, shown to checkers and audited, so they follow the
 * rule of {@link id.cbs.syariah.audit.AuditableAction}: text, numbers, booleans, maps and lists, and
 * never a secret. They come back to the handler as read from JSON, so an amount belongs in them as text.
 *
 * @param kind what is asked for, e.g. {@code STAFF_MEMBER_CREATE}; its handler applies it
 * @param subjectType the kind of record it is about, e.g. {@code STAFF_MEMBER}
 * @param subjectId identifies that record; a subject has at most one Pending request
 * @param aboutUsername the staff member it is about, who may not check it, or {@code null}
 * @param branchCode the branch whose staff may see and act on it, besides HQ, when it is about a record that
 *     belongs to a branch; {@code null} when it is not limited to a branch
 * @param before the record's current values, or {@code null} when it does not exist yet
 * @param after the values asked for
 */
public record NewApprovalRequest(
        String kind,
        String subjectType,
        String subjectId,
        String aboutUsername,
        String branchCode,
        Map<String, Object> before,
        Map<String, Object> after) {

    public NewApprovalRequest {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(subjectType, "subjectType");
        Objects.requireNonNull(subjectId, "subjectId");
        Objects.requireNonNull(after, "after");
    }

    /** A request that is not limited to a branch. */
    public NewApprovalRequest(String kind, String subjectType, String subjectId, String aboutUsername,
            Map<String, Object> before, Map<String, Object> after) {
        this(kind, subjectType, subjectId, aboutUsername, null, before, after);
    }

    /** Leaves out the values and the subject, which may be customer data. */
    @Override
    public String toString() {
        return "NewApprovalRequest[kind=" + kind + "]";
    }
}
