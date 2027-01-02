package id.cbs.syariah.approval;

import java.util.Map;

/**
 * An approved request, as its handler receives it. {@code before} and {@code after} are as read from
 * JSON: whole numbers may come back as {@code Integer} or {@code Long}.
 *
 * @param branchCode the branch the request is limited to, or {@code null}
 */
public record ApprovalRequest(
        long id,
        String kind,
        String subjectType,
        String subjectId,
        String branchCode,
        String maker,
        Map<String, Object> before,
        Map<String, Object> after) {
    /** Leaves out the values and the subject, which may be customer data. */
    @Override
    public String toString() {
        return "ApprovalRequest[id=" + id + ", kind=" + kind + "]";
    }
}
