package id.cbs.syariah.staff;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A staff member to add to the directory. New staff members are always {@link StaffStatus#ACTIVE}.
 * The username must be in the form Keycloak stores it: lower case, no spaces.
 */
record NewStaffMember(
        @NotBlank @Pattern(regexp = USERNAME_PATTERN, message = "must be 3-64 lower-case letters, digits, '.', '_' or '-'")
                String username,
        @NotBlank @Size(max = 200) @Pattern(regexp = PERSON_NAME_PATTERN, message = PERSON_NAME_MESSAGE) String fullName,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Pattern(regexp = BRANCH_CODE_PATTERN, message = BRANCH_CODE_MESSAGE) String branchCode) {

    static final String USERNAME_PATTERN = "[a-z0-9._-]{3,64}";

    /** Keycloak's person-name-prohibited-characters rule, which the realm applies to the name. */
    static final String PERSON_NAME_PATTERN = "[^<>&\"\\v$%!#?§;*~/\\\\|^=\\[\\]{}()\\p{Cntrl}]+";
    static final String PERSON_NAME_MESSAGE = "must not contain < > & \" $ % ! # ? § ; * ~ / \\ | ^ = [ ] { } ( ) or control characters";

    /** The realm's {@code branch} attribute rule. */
    static final String BRANCH_CODE_PATTERN = "[0-9]{3}";
    static final String BRANCH_CODE_MESSAGE = "must be three digits";
}
