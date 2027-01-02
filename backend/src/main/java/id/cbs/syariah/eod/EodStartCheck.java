package id.cbs.syariah.eod;

import id.cbs.syariah.businessdate.ClosingDay;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** The rules for starting a run, checked when HQ asks for it and again when it is approved. */
@Component
class EodStartCheck {

    /** The longest step from one business date to the next (issue #21, C1). */
    static final int MAX_DAYS_AHEAD = 14;

    private final EodRuns runs;
    private final RunLock runLock;

    EodStartCheck(EodRuns runs, RunLock runLock) {
        this.runs = runs;
        this.runLock = runLock;
    }

    /**
     * Whether a run from one date to the other may start now. Returns the interrupted run it would
     * replace, if there is one.
     */
    Optional<EodRun> check(ClosingDay.Day day, LocalDate businessDate, LocalDate nextBusinessDate) {
        if (!nextBusinessDate.isAfter(businessDate) || nextBusinessDate.isAfter(businessDate.plusDays(MAX_DAYS_AHEAD))) {
            throw new InvalidEodRequestException("must be 1 to " + MAX_DAYS_AHEAD + " days after the business date");
        }
        var running = runs.findRunning();
        if (running.isPresent() && runLock.isHeld(running.get().id())) {
            throw new EodConflictException(EodConflictException.Reason.EOD_ALREADY_RUNNING, "EOD is already running");
        }
        if (!day.date().equals(businessDate)) {
            throw new EodConflictException(EodConflictException.Reason.BUSINESS_DATE_CHANGED,
                    businessDate + " is not the current business date");
        }
        return running;
    }
}
