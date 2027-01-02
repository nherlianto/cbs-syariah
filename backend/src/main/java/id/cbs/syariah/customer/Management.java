package id.cbs.syariah.customer;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** What makes a {@link Person} a member of an entity's management. */
record Management(
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String position) {

    Management {
        position = Text.clean(position);
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "Management[...]";
    }
}
