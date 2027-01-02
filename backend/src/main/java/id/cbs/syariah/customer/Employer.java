package id.cbs.syariah.customer;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Where the customer works. */
record Employer(
        @NotNull @Size(max = 200) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String name,
        @Size(max = 300) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String address,
        @Pattern(regexp = "[+]?[0-9]{5,15}", message = "must be 5 to 15 digits, optionally after a +") String phone) {

    Employer {
        name = Text.clean(name);
        address = Text.clean(address);
        phone = Text.clean(phone);
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "Employer[...]";
    }
}
