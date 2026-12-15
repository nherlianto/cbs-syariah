package id.cbs.syariah.audit;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which audit records to list. Every part is optional; a subject id needs its subject type, and the
 * business date range is inclusive at both ends.
 */
record AuditQuery(String subjectType, String subjectId, LocalDate from, LocalDate to) {

    /** The criteria as written to the audit record of the read itself. */
    Map<String, Object> asAuditValues(int page, int size) {
        var values = new LinkedHashMap<String, Object>();
        values.put("subjectType", subjectType);
        values.put("subjectId", subjectId);
        values.put("from", from == null ? null : from.toString());
        values.put("to", to == null ? null : to.toString());
        values.put("page", page);
        values.put("size", size);
        return values;
    }
}
