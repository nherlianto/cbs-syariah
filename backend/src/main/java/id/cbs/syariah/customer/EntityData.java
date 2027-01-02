package id.cbs.syariah.customer;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * What the bank holds about an entity: the identification data of POJK 8/2023, Pasal 25, 27 and 28, its
 * people, and the risk level. Text is cleaned, and blank text is missing. {@link EntityRules} holds the
 * rules that one field's constraint cannot express. Lists keep the order they were entered in.
 *
 * @param name without the legal form
 * @param npwp 16 digits; an older number of 15 digits has a 0 in front
 * @param deedNumber of the deed of establishment, or a PT Perorangan's statement of establishment
 * @param registrationNumber at the Ministry of Law
 * @param address the registered address
 * @param businessAddress where it does business, when that is somewhere else
 * @param owners for the legal forms that list them, otherwise empty
 * @param ownersStatedOn when the entity stated in writing who its beneficial owners are, and where their funds come from
 * @param riskReason why the risk level was chosen
 */
record EntityData(
        @NotNull @Size(max = CustomerData.MAX_NAME_LENGTH)
                @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String name,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) LegalForm legalForm,
        @NotNull @Pattern(regexp = NPWP, message = NPWP_MESSAGE) String npwp,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String establishedIn,
        @NotNull @JsonDeserialize(using = Strict.Date.class) LocalDate establishedOn,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String deedNumber,
        @NotNull @JsonDeserialize(using = Strict.Date.class) LocalDate deedDate,
        @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String amendmentNumber,
        @JsonDeserialize(using = Strict.Date.class) LocalDate amendmentDate,
        @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String registrationNumber,
        @NotNull @Size(min = 1, max = 20) List<@NotNull @Valid Licence> licences,
        @NotNull @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String lineOfBusiness,
        @NotNull @Size(max = 1000) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String activities,
        @NotNull @Valid Address address,
        @Valid Address businessAddress,
        @NotNull @Pattern(regexp = Text.PHONE, message = Text.PHONE_MESSAGE) String phone,
        @Email @Size(max = 254) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String email,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) EntitySourceOfFunds sourceOfFunds,
        @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String sourceOfFundsOther,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) Purpose purpose,
        @Size(max = 100) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String purposeOther,
        @Size(max = 100) List<@NotNull @Valid Owner> owners,
        @NotNull @JsonDeserialize(using = Strict.Date.class) LocalDate ownersStatedOn,
        @NotNull @Size(min = 1, max = 50) List<@NotNull @Valid Person> people,
        @NotNull @JsonDeserialize(using = Strict.Constant.class) RiskLevel riskLevel,
        @NotNull @Size(max = 500) @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String riskReason) {

    static final String NPWP = "[0-9]{16}";
    static final String NPWP_MESSAGE = "must be 16 digits";

    EntityData {
        name = Text.clean(name);
        npwp = Text.clean(npwp);
        establishedIn = Text.clean(establishedIn);
        deedNumber = Text.clean(deedNumber);
        amendmentNumber = Text.clean(amendmentNumber);
        registrationNumber = Text.clean(registrationNumber);
        licences = copy(licences);
        lineOfBusiness = Text.clean(lineOfBusiness);
        activities = Text.clean(activities);
        phone = Text.clean(phone);
        email = Text.clean(email);
        sourceOfFundsOther = Text.clean(sourceOfFundsOther);
        purposeOther = Text.clean(purposeOther);
        owners = owners == null ? List.of() : copy(owners);
        people = copy(people);
        riskReason = Text.clean(riskReason);
    }

    /** Nulls inside are kept for validation to report. */
    private static <T> List<T> copy(List<T> list) {
        return list == null ? null : Collections.unmodifiableList(new ArrayList<>(list));
    }

    List<String> licenceNumbers() {
        return licences.stream().map(Licence::number).toList();
    }

    /** Whether the fields that the search for possible duplicates compares are the same. */
    boolean sameIdentityAs(EntityData other) {
        return name.equals(other.name) && licenceNumbers().equals(other.licenceNumbers());
    }

    /** The strongest PEP status among its people, for which the risk level was given. */
    PepStatus strongestPepStatus() {
        var all = people.stream().map(Person::pepStatus).toList();
        return all.contains(PepStatus.PEP) ? PepStatus.PEP
                : all.contains(PepStatus.FAMILY_OR_ASSOCIATE) ? PepStatus.FAMILY_OR_ASSOCIATE : PepStatus.NONE;
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "EntityData[...]";
    }
}
