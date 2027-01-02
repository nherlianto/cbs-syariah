package id.cbs.syariah.customer;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import tools.jackson.databind.annotation.JsonDeserialize;

/** A licence of an entity to do what it does. */
record Licence(
        @NotNull @JsonDeserialize(using = Strict.Constant.class) LicenceType type,
        @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String typeOther,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String number,
        @NotNull @JsonDeserialize(using = Strict.Date.class) LocalDate issuedOn) {

    Licence {
        typeOther = Text.clean(typeOther);
        number = Text.clean(number);
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "Licence[...]";
    }
}
