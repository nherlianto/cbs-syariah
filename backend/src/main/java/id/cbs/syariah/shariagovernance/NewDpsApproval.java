package id.cbs.syariah.shariagovernance;

import java.time.LocalDate;
import java.util.Objects;

/**
 * What a DPS member approves.
 *
 * @param subjectType the kind of record, e.g. {@code TABUNGAN_PRODUCT}
 * @param subjectId that record, with its version when it has versions
 * @param fatwa the DSN-MUI ruling it relies on, by number
 * @param opinionNumber of the signed opinion that the approval rests on
 * @param opinionDate not after the business date
 * @param approvalRequestId the Approval Request that the member approved
 */
public record NewDpsApproval(
        String subjectType, String subjectId, String fatwa, String opinionNumber, LocalDate opinionDate, long approvalRequestId) {

    public NewDpsApproval {
        Objects.requireNonNull(subjectType, "subjectType");
        Objects.requireNonNull(subjectId, "subjectId");
        Objects.requireNonNull(fatwa, "fatwa");
        Objects.requireNonNull(opinionNumber, "opinionNumber");
        Objects.requireNonNull(opinionDate, "opinionDate");
    }
}
