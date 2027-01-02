package id.cbs.syariah.customer;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** An address in Indonesia, as on the KTP. */
record Address(
        @NotNull @Size(max = 200) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String street,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String kelurahan,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String kecamatan,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String city,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String province,
        @NotNull @Pattern(regexp = "[0-9]{5}", message = "must be 5 digits") String postalCode) {

    Address {
        street = Text.clean(street);
        kelurahan = Text.clean(kelurahan);
        kecamatan = Text.clean(kecamatan);
        city = Text.clean(city);
        province = Text.clean(province);
        postalCode = Text.clean(postalCode);
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "Address[...]";
    }
}
