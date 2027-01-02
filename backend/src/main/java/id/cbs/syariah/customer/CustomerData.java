package id.cbs.syariah.customer;

import com.fasterxml.jackson.annotation.JsonFormat;
import id.cbs.syariah.shared.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * What the bank holds about an individual customer: the identification data of POJK 8/2023, Pasal 25,
 * and the risk level. Text is cleaned, and blank text is missing. {@link CustomerRules} holds the rules
 * that one field's constraint cannot express.
 *
 * @param nationality ISO country code; only {@code ID} for now
 * @param address as on the KTP
 * @param currentAddress where the customer lives, when that is somewhere else
 * @param actsForSelf the maker's confirmation that there is no other beneficial owner
 * @param riskReason why the risk level was chosen
 */
record CustomerData(
        @NotNull @Pattern(regexp = NIK, message = NIK_MESSAGE) String nik,
        @NotNull @Size(max = MAX_NAME_LENGTH)
                @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String fullName,
        @Size(max = MAX_NAME_LENGTH) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String alias,
        @NotNull @JsonDeserialize(using = Strict.Date.class) LocalDate birthDate,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String birthPlace,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) Gender gender,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) MaritalStatus maritalStatus,
        @NotNull String nationality,
        @NotNull @Size(max = MAX_NAME_LENGTH)
                @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String motherMaidenName,
        @NotNull @Valid Address address,
        @Valid Address currentAddress,
        @NotNull @Pattern(regexp = Text.PHONE, message = Text.PHONE_MESSAGE) String mobileNumber,
        @Email @Size(max = 254) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String email,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String occupation,
        @Valid Employer employer,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) SourceOfFunds sourceOfFunds,
        @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String sourceOfFundsOther,
        @NotNull @PositiveOrZero @Digits(integer = 17, fraction = Money.SCALE) @JsonFormat(shape = JsonFormat.Shape.STRING)
                BigDecimal yearlyIncome,
        @Digits(integer = 17, fraction = Money.SCALE) @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal netWorth,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) Purpose purpose,
        @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String purposeOther,
        @NotNull @JsonDeserialize(using = Strict.YesOrNo.class) Boolean actsForSelf,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) PepStatus pepStatus,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) RiskLevel riskLevel,
        @NotNull @Size(max = 500) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String riskReason) {

    static final String NIK = "[0-9]{16}";
    static final String NIK_MESSAGE = "must be 16 digits";
    static final int MAX_NAME_LENGTH = 200;

    CustomerData {
        nik = Text.clean(nik);
        fullName = Text.clean(fullName);
        alias = Text.clean(alias);
        birthPlace = Text.clean(birthPlace);
        nationality = Text.clean(nationality);
        motherMaidenName = Text.clean(motherMaidenName);
        mobileNumber = Text.clean(mobileNumber);
        email = Text.clean(email);
        occupation = Text.clean(occupation);
        sourceOfFundsOther = Text.clean(sourceOfFundsOther);
        yearlyIncome = rupiah(yearlyIncome);
        netWorth = rupiah(netWorth);
        purposeOther = Text.clean(purposeOther);
        riskReason = Text.clean(riskReason);
    }

    /**
     * The amount as {@link Money} keeps it, so that equal amounts are equal. One that Money refuses, or
     * that is too long to be worth expanding, is left as it is for validation to report.
     */
    private static BigDecimal rupiah(BigDecimal amount) {
        if (amount == null || amount.precision() > 40 || Math.abs((long) amount.scale()) > 40
                || amount.stripTrailingZeros().scale() > Money.SCALE) {
            return amount;
        }
        return new Money(amount).amount();
    }

    /** Whether the fields that the search for possible duplicates compares are the same. */
    boolean sameIdentityAs(CustomerData other) {
        return fullName.equals(other.fullName) && birthDate.equals(other.birthDate)
                && motherMaidenName.equals(other.motherMaidenName);
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "CustomerData[...]";
    }
}
