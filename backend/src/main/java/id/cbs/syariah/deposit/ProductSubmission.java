package id.cbs.syariah.deposit;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import id.cbs.syariah.shared.Money;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.Map;

/**
 * What HQ sends to ask for a product or a new version of one. There is deliberately no place for a bonus or a rate:
 * a bonus wadiah is voluntary and never told in advance (fatwa DSN-MUI 02/DSN-MUI/IV/2000).
 *
 * @param fatwa the DSN-MUI ruling that the product relies on, by number
 * @param opinionNumber of the signed opinion of the DPS
 * @param opinionDate as {@code yyyy-MM-dd}; text, because JSON numbers would otherwise be read as dates
 * @param other whatever else was sent, such as a rate: refused, rather than silently left out
 */
record ProductSubmission(
        @NotNull @Pattern(regexp = CODE, message = CODE_MESSAGE) String code,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE) String name,
        @NotNull @PositiveOrZero @Digits(integer = 17, fraction = Money.SCALE) BigDecimal minimumFirstDeposit,
        @NotNull @PositiveOrZero @Digits(integer = 17, fraction = Money.SCALE) BigDecimal minimumBalance,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE) String fatwa,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String opinionNumber,
        @NotNull String opinionDate,
        @JsonAnySetter @Size(max = 0, message = "must not be sent: a product has no other fields") Map<String, Object> other) {

    static final String CODE = "[A-Z][A-Z0-9_]{0,19}";
    static final String CODE_MESSAGE = "must be 1 to 20 upper-case letters, digits and underscores, starting with a letter";

    ProductSubmission {
        name = Text.clean(name);
        fatwa = Text.clean(fatwa);
        opinionNumber = Text.clean(opinionNumber);
    }
}
