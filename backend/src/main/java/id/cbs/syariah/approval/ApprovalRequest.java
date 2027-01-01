package id.cbs.syariah.approval;

import java.util.Map;

/**
 * An approved request, as its handler receives it. {@code before} and {@code after} are as read from
 * JSON: whole numbers may come back as {@code Integer} or {@code Long}.
 */
public record ApprovalRequest(
        long id,
        String kind,
        String subjectType,
        String subjectId,
        String maker,
        Map<String, Object> before,
        Map<String, Object> after) {}
