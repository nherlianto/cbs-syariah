package id.cbs.syariah.approval;

import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * Counts business days as Monday to Friday. Public holidays count as business days, because the
 * system has no holiday calendar (issue #5, C3).
 */
final class BusinessDays {

    private BusinessDays() {}

    /** The {@code days}-th business day after {@code start}, which may itself fall on a weekend. */
    static LocalDate after(LocalDate start, int days) {
        if (days < 1) {
            throw new IllegalArgumentException("days must be at least 1");
        }
        var date = start;
        for (int counted = 0; counted < days; ) {
            date = date.plusDays(1);
            if (date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY) {
                counted++;
            }
        }
        return date;
    }
}
