package id.cbs.syariah.customer;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import tools.jackson.databind.annotation.JsonDeserialize;

/** What lets a {@link Person} act for the entity towards the bank. The power of attorney is only for that basis. */
record Representative(
        @NotNull @JsonDeserialize(using = Strict.Constant.class) AuthorityBasis basis,
        @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String powerNumber,
        @JsonDeserialize(using = Strict.Date.class) LocalDate powerDate,
        @NotNull @Pattern(regexp = Text.PHONE, message = Text.PHONE_MESSAGE) String mobileNumber) {

    Representative {
        powerNumber = Text.clean(powerNumber);
        mobileNumber = Text.clean(mobileNumber);
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "Representative[...]";
    }
}
