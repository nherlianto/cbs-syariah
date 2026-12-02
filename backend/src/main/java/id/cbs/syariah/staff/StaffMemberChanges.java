package id.cbs.syariah.staff;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The fields of a staff member that may change. The username never changes; it may be sent
 * back unchanged, but a different value is rejected rather than silently ignored.
 */
record StaffMemberChanges(
        String username,
        @NotBlank @Size(max = 200) String fullName,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(max = 10) String branchCode) {}
