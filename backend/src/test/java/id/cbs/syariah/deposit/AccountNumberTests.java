package id.cbs.syariah.deposit;

import static org.assertj.core.api.Assertions.assertThat;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import org.junit.jupiter.api.Test;

/** Issue #53, R10: the last digit gives away one mistyped digit. */
class AccountNumberTests {

    /** From the right, every second digit doubled; the sum of all digits is a multiple of ten. */
    static boolean passesLuhn(String number) {
        int sum = 0;
        boolean twice = false;
        for (char c : new StringBuilder(number).reverse().toString().toCharArray()) {
            int value = (c - '0') * (twice ? 2 : 1);
            sum += value / 10 + value % 10;
            twice = !twice;
        }
        return sum % 10 == 0;
    }

    @Test
    void knownNumbers() {
        // 7992739871 with check digit 3 is the usual published example of the Luhn algorithm.
        assertThat(passesLuhn("79927398713")).isTrue();
        assertThat(AccountNumbers.of(7992739871L)).isEqualTo("079927398713");
        assertThat(AccountNumbers.of(1)).isEqualTo("000000000018");
        assertThat(AccountNumbers.of(99_999_999_999L)).hasSize(12).matches(AccountNumberTests::passesLuhn);
    }

    @Property
    void anyOneMistypedDigitIsDetected(@ForAll @LongRange(min = 1, max = 99_999_999_999L) long sequence,
            @ForAll @IntRange(max = 11) int position, @ForAll @IntRange(min = 1, max = 9) int off) {
        var number = AccountNumbers.of(sequence);
        assertThat(number).matches(AccountNumbers.PATTERN).startsWith("%011d".formatted(sequence));
        assertThat(passesLuhn(number)).isTrue();

        var mistyped = new StringBuilder(number);
        mistyped.setCharAt(position, (char) ('0' + (number.charAt(position) - '0' + off) % 10));
        assertThat(passesLuhn(mistyped.toString())).isFalse();
    }
}
