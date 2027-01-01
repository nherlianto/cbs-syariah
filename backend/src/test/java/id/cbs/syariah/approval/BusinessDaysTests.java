package id.cbs.syariah.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Monday to Friday count, whatever the public holidays (issue #5, C3). */
class BusinessDaysTests {

    @ParameterizedTest
    @CsvSource({
        "2020-01-06, 5, 2020-01-13", // Monday
        "2020-01-07, 5, 2020-01-14",
        "2020-01-08, 5, 2020-01-15",
        "2020-01-09, 5, 2020-01-16",
        "2020-01-10, 5, 2020-01-17", // Friday
        "2020-01-11, 5, 2020-01-17", // Saturday
        "2020-01-12, 5, 2020-01-17", // Sunday
        "2020-01-09, 1, 2020-01-10",
        "2020-01-10, 1, 2020-01-13",
        "2020-01-06, 10, 2020-01-20",
        "2020-02-27, 2, 2020-03-02", // leap year, month end
        "2020-12-31, 1, 2021-01-01", // a public holiday still counts
        "2020-12-31, 2, 2021-01-04"
    })
    void countsMondayToFriday(LocalDate start, int days, LocalDate expected) {
        assertThat(BusinessDays.after(start, days)).isEqualTo(expected);
    }

    @Test
    void needsAtLeastOneDay() {
        assertThatThrownBy(() -> BusinessDays.after(LocalDate.of(2020, 1, 6), 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
