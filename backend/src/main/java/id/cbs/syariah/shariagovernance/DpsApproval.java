package id.cbs.syariah.shariagovernance;

import java.time.LocalDate;

/** A recorded decision of the tenant's DPS. */
public record DpsApproval(
        long id, String subjectType, String subjectId, String fatwa, String opinionNumber, LocalDate opinionDate, String approvedBy,
        LocalDate businessDate, long approvalRequestId) {}
