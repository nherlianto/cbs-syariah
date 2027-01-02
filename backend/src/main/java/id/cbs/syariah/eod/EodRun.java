package id.cbs.syariah.eod;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * One attempt to close a business date, as it is stored and as {@code /api/eod} returns it.
 *
 * @param failureCode set only for a failed run, e.g. {@code CONTROL_ACCOUNT_MISMATCH}
 * @param mismatches empty unless the run failed on the control accounts
 */
record EodRun(
        long id,
        LocalDate businessDate,
        LocalDate nextBusinessDate,
        EodStatus status,
        Instant startedAt,
        Instant endedAt,
        long approvalRequestId,
        String failureCode,
        List<Mismatch> mismatches) {

    EodRun interrupted() {
        return new EodRun(id, businessDate, nextBusinessDate, EodStatus.INTERRUPTED, startedAt, endedAt, approvalRequestId,
                failureCode, mismatches);
    }
}
