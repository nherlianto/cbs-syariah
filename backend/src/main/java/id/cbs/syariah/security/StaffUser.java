package id.cbs.syariah.security;

import java.util.Objects;
import java.util.Set;

/**
 * An authenticated staff member of one tenant (one BPRS).
 *
 * @param username the Keycloak username, recorded as the user in the audit log
 * @param fullName display name
 * @param tenantId the tenant the staff member belongs to, from the token's {@code tenant} claim;
 *     each of their transactions is scoped to it
 * @param branchCode the staff member's home branch within that tenant
 * @param roles staff roles from the token; unknown realm roles are dropped
 */
public record StaffUser(String username, String fullName, String tenantId, String branchCode, Set<StaffRole> roles) {

    public StaffUser {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(branchCode, "branchCode");
        if (tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        roles = Set.copyOf(roles);
        if (roles.contains(StaffRole.PLATFORM_OPERATOR)) {
            throw new IllegalArgumentException("A Platform Operator belongs to no tenant and is not a StaffUser");
        }
    }

    public boolean hasRole(StaffRole role) {
        return roles.contains(role);
    }

    /**
     * Whether this staff member may see data of the given branch of their own tenant: their own
     * branch, or any with an HQ role.
     */
    public boolean canAccessBranch(String otherBranchCode) {
        return hasRole(StaffRole.HQ) || branchCode.equals(otherBranchCode);
    }
}
