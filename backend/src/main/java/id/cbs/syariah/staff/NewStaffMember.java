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
        @NotBlank @Size(max = 200) String fullName,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(max = 10) String branchCode) {

    static final String USERNAME_PATTERN = "[a-z0-9._-]{3,64}";
}
