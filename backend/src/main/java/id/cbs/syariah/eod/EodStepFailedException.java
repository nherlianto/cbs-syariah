package id.cbs.syariah.eod;

import java.util.List;

/**
 * Ends a run with a fixed code. Spring Batch stores an exception's message and stack trace in tables that
 * all tenants share, so this has neither a cause nor a stack trace, and its message is only the code
 * (issue #21, C4). Whoever throws it logs the cause.
 */
class EodStepFailedException extends RuntimeException {

    static final String STEP_FAILED = "STEP_FAILED";
    static final String CONTROL_ACCOUNT_MISMATCH = "CONTROL_ACCOUNT_MISMATCH";

    private final String code;
    private final transient List<Mismatch> mismatches;

    EodStepFailedException(String code, List<Mismatch> mismatches) {
        super(code, null, false, false);
        this.code = code;
        this.mismatches = List.copyOf(mismatches);
    }

    String code() {
        return code;
    }

    List<Mismatch> mismatches() {
        return mismatches;
    }
}
