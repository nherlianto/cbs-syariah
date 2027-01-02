package id.cbs.syariah.customer;

import com.fasterxml.jackson.annotation.JsonFormat;
import id.cbs.syariah.shared.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * What is held about a {@link Person} who in the end owns, controls or benefits from the entity: the data
 * of POJK 8/2023, Pasal 33.
 *
 * @param description how they control or benefit from the entity; needed for {@link OwnershipBasis#CONTROL}
 * @param address as on the KTP
 * @param currentAddress where they live, when that is somewhere else
 */
record BeneficialOwner(
        @NotNull @JsonDeserialize(using = Strict.Constant.class) OwnershipBasis basis,
        @Size(max = 500) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String description,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) RiskLevel riskLevel,
        @Size(max = CustomerData.MAX_NAME_LENGTH)
                @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String alias,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String birthPlace,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) Gender gender,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) MaritalStatus maritalStatus,
        @NotNull @Valid Address address,
        @Valid Address currentAddress,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String occupation,
        @Valid Employer employer,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) SourceOfFunds sourceOfFunds,
        @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String sourceOfFundsOther,
        @NotNull @PositiveOrZero @Digits(integer = 17, fraction = Money.SCALE) @JsonFormat(shape = JsonFormat.Shape.STRING)
                BigDecimal yearlyIncome) {

    BeneficialOwner {
        description = Text.clean(description);
        alias = Text.clean(alias);
        birthPlace = Text.clean(birthPlace);
        occupation = Text.clean(occupation);
        sourceOfFundsOther = Text.clean(sourceOfFundsOther);
        yearlyIncome = CustomerData.rupiah(yearlyIncome);
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "BeneficialOwner[...]";
    }
}
