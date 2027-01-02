package id.cbs.syariah.customer;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Who owns a part of an entity.
 *
 * @param identityNumber a person's NIK, or an entity's NPWP
 */
record Owner(
        @NotNull @JsonDeserialize(using = Strict.Constant.class) OwnerType type,
        @NotNull @Size(max = CustomerData.MAX_NAME_LENGTH)
                @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String name,
        @NotNull @Pattern(regexp = CustomerData.NIK, message = CustomerData.NIK_MESSAGE) String identityNumber,
        @NotNull @DecimalMin("0.01") @DecimalMax("100") @Digits(integer = 3, fraction = SCALE)
                @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal percentage) {

    static final int SCALE = 2;

    Owner {
        name = Text.clean(name);
        identityNumber = Text.clean(identityNumber);
        // So that equal percentages are equal. One that does not fit is left for validation to report.
        if (percentage != null && percentage.precision() <= 40 && Math.abs((long) percentage.scale()) <= 40
                && percentage.stripTrailingZeros().scale() <= SCALE) {
            percentage = percentage.setScale(SCALE);
        }
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "Owner[...]";
    }
}
