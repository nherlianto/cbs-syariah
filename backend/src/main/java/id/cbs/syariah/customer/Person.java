package id.cbs.syariah.customer;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Someone behind an entity, recorded once whatever their roles; a role they do not have is {@code null}.
 * This is data of the entity's CIF and not a CIF. That the same person may be a customer is not looked up,
 * because it would show one branch's customers to another (issue #42, R13).
 */
record Person(
        @NotNull @Size(max = CustomerData.MAX_NAME_LENGTH)
                @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String fullName,
        @NotNull @Pattern(regexp = CustomerData.NIK, message = CustomerData.NIK_MESSAGE) String nik,
        @NotNull @JsonDeserialize(using = Strict.Date.class) LocalDate birthDate,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) PepStatus pepStatus,
        @Valid Management management,
        @Valid Representative representative,
        @Valid BeneficialOwner beneficialOwner) {

    Person {
        fullName = Text.clean(fullName);
        nik = Text.clean(nik);
    }

    @JsonIgnore
    boolean hasRole() {
        return management != null || representative != null || beneficialOwner != null;
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "Person[...]";
    }
}
