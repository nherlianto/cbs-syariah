package id.cbs.syariah.audit;

import java.util.List;

/** One page of the audit log, newest first. */
record AuditPage(List<AuditRecord> content, int page, int size, long totalElements) {

    AuditPage {
        content = List.copyOf(content);
    }
}
