package id.cbs.syariah.staff;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Request validation rules (AC3), without the web layer. Test data is synthetic. */
class StaffMemberValidationTests {

    static jakarta.validation.ValidatorFactory factory;
    static Validator validator;

    @BeforeAll
    static void createValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    static Set<String> invalidFields(Object request) {
        return validator.validate(request).stream()
                .map(ConstraintViolation::getPropertyPath)
                .map(Object::toString)
                .collect(Collectors.toSet());
    }

    static NewStaffMember valid() {
        return new NewStaffMember("staf.uji01", "Staf Uji", "uji01@contoh.test", "001");
    }

    @Test
    void aWellFormedRequestIsValid() {
        assertThat(invalidFields(valid())).isEmpty();
        assertThat(invalidFields(new StaffMemberChanges(null, "Staf Uji", "uji01@contoh.test", "001"))).isEmpty();
    }

    @Test
    void invalidEmailIsAFieldError() {
        assertThat(invalidFields(new NewStaffMember("staf.uji01", "Staf Uji", "bukan-email", "001")))
                .containsExactly("email");
        assertThat(invalidFields(new StaffMemberChanges(null, "Staf Uji", "bukan-email", "001")))
                .containsExactly("email");
    }

    @Test
    void blankFieldsAreFieldErrors() {
        assertThat(invalidFields(new NewStaffMember(null, " ", "", null)))
                .containsExactlyInAnyOrder("username", "fullName", "email", "branchCode");
        assertThat(invalidFields(new StaffMemberChanges(null, " ", "", null)))
                .containsExactlyInAnyOrder("fullName", "email", "branchCode");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Staf.Uji01", "staf.uji01 ", " staf.uji01", "staf uji", "su", "staf/uji", "stáf.uji"})
    void usernamesMustBeInKeycloaksLowerCaseForm(String username) {
        assertThat(invalidFields(new NewStaffMember(username, "Staf Uji", "uji01@contoh.test", "001")))
                .containsExactly("username");
    }

    /** Review of #24: Keycloak's user profile refuses these, which surfaced as a 502 after the row was written. */
    @ParameterizedTest
    @ValueSource(strings = {"Ahmad (Kasir)", "Siti <Teller>", "A & B", "Nama; Lain", "Nama\tTab", "50%", "Uji = Uji"})
    void fullNamesKeycloakRefusesAreFieldErrors(String fullName) {
        assertThat(invalidFields(new NewStaffMember("staf.uji01", fullName, "uji01@contoh.test", "001")))
                .containsExactly("fullName");
        assertThat(invalidFields(new StaffMemberChanges(null, fullName, "uji01@contoh.test", "001")))
                .containsExactly("fullName");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Siti Nur'aini", "Abdul-Rahman, S.E.", "Dewi Lestari"})
    void ordinaryNamesWithPunctuationAreValid(String fullName) {
        assertThat(invalidFields(new NewStaffMember("staf.uji01", fullName, "uji01@contoh.test", "001"))).isEmpty();
    }

    /** Review of #24: the realm's branch attribute is exactly three digits, so the directory asks the same. */
    @ParameterizedTest
    @ValueSource(strings = {"0010", "01", "1", "abc", "00a"})
    void branchCodesAreThreeDigits(String branchCode) {
        assertThat(invalidFields(new NewStaffMember("staf.uji01", "Staf Uji", "uji01@contoh.test", branchCode)))
                .containsExactly("branchCode");
        assertThat(invalidFields(new StaffMemberChanges(null, "Staf Uji", "uji01@contoh.test", branchCode)))
                .containsExactly("branchCode");
    }

    @Test
    void lengthLimitsMatchTheColumns() {
        String user64 = "u".repeat(64);
        String name200 = "n".repeat(200);
        // Long domain, not a long local part: @Email caps the local part at 64 characters.
        String domain248 = "a".repeat(63) + "." + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(56);
        String email254 = "uji01@" + domain248;
        assertThat(email254).hasSize(254);

        assertThat(invalidFields(new NewStaffMember(user64, name200, email254, "001"))).isEmpty();
        assertThat(invalidFields(new NewStaffMember(user64 + "u", name200 + "n", "uji012@" + domain248, "0001")))
                .containsExactlyInAnyOrder("username", "fullName", "email", "branchCode");
    }
}
