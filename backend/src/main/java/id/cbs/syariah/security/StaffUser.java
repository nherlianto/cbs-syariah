package id.cbs.syariah.security;

import java.util.Objects;
import java.util.Set;

/**
 * An authenticated member of the bank's staff.
 *
 * @param username the Keycloak username, recorded as the user in the audit log
 * @param fullName display name
 * @param branchCode the staff member's home branch
 * @param roles staff roles from the token; unknown realm roles are dropped
 */
public record StaffUser(String username, String fullName, String branchCode, Set<StaffRole> roles) {

    public StaffUser {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(branchCode, "branchCode");
        roles = Set.copyOf(roles);
    }

    public boolean hasRole(StaffRole role) {
        return roles.contains(role);
    }

    /** Whether this staff member may see data of the given branch: their own, or any with an HQ role. */
    public boolean canAccessBranch(String otherBranchCode) {
        return hasRole(StaffRole.HQ) || branchCode.equals(otherBranchCode);
    }
}
