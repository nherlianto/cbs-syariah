package id.cbs.syariah.staff;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The fields of a staff member that may change. The username never changes; it may be sent
 * back unchanged, but a different value is rejected rather than silently ignored.
 */
record StaffMemberChanges(
        String username,
        @NotBlank @Size(max = 200)
                @Pattern(regexp = NewStaffMember.PERSON_NAME_PATTERN, message = NewStaffMember.PERSON_NAME_MESSAGE)
                String fullName,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Pattern(regexp = NewStaffMember.BRANCH_CODE_PATTERN, message = NewStaffMember.BRANCH_CODE_MESSAGE)
                String branchCode) {}
