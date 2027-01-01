package id.cbs.syariah.ledger;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which journals to list. Every part is optional; the business date range is inclusive at both ends,
 * the reference matches exactly, and a GL account selects journals with a visible line on it.
 */
record JournalQuery(LocalDate from, LocalDate to, String reference, String glAccount) {

    /** The criteria as written to the audit record of the inquiry. */
    Map<String, Object> asAuditValues(int page, int size) {
        var values = new LinkedHashMap<String, Object>();
        values.put("from", from == null ? null : from.toString());
        values.put("to", to == null ? null : to.toString());
        values.put("reference", reference);
        values.put("glAccount", glAccount);
        values.put("page", page);
        values.put("size", size);
        return values;
    }
}
