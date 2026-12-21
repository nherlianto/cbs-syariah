package id.cbs.syariah.staff;

import id.cbs.syariah.security.StaffRole;
import java.util.List;
import java.util.Set;

/**
 * Staff Members' Keycloak users (ADR 0012): the directory writes every change through to them.
 * Every call is scoped to one tenant and never touches a user whose {@code tenant} attribute is
 * another tenant's. Calls set state rather than toggle it, so repeating one is safe. A call either
 * applies completely or, when Keycloak fails partway, undoes what it applied and throws
 * {@link StaffAccountsUnavailableException}. Called inside the directory's transaction, it also
 * undoes its change if that transaction then rolls back.
 */
interface StaffAccounts {

    /**
     * Creates each user with no password, the tenant's {@code tenant} attribute, the account's
     * {@code branch} attribute and realm roles, and sends the Keycloak email asking them to set a
     * password. A user of the same tenant left behind by an earlier failed attempt (no credentials,
     * no groups, no roles beyond the realm default and those asked for) is brought to this state
     * instead.
     *
     * @throws DuplicateStaffMemberException when any other user has the username, or any user has
     *     the email
     */
    void create(String tenantId, List<StaffAccount> accounts);

    /**
     * Sets the user's name, email and {@code branch} attribute, leaving its username, tenant,
     * roles and enabled state as they are, and ends their Keycloak sessions when {@code endSessions}.
     *
     * @throws StaffAccountNotFoundException when no user of this tenant has the username
     * @throws DuplicateStaffMemberException when another user has the email
     */
    void update(String tenantId, StaffAccount account, boolean endSessions);

    /**
     * Whether any user of this tenant holds the HQ realm role, not counting an unused leftover (as
     * {@link #create} defines it) whose username is in {@code retrying}: one left by an earlier failed
     * attempt at the same onboarding, which {@code create} replaces.
     */
    boolean tenantHasHqStaff(String tenantId, Set<String> retrying);

    /** What the directory holds about a Staff Member's Keycloak user. */
    record StaffAccount(String username, String fullName, String email, String branchCode, Set<StaffRole> roles) {

        public StaffAccount {
            roles = Set.copyOf(roles);
        }

        static StaffAccount of(StaffMember member, Set<StaffRole> roles) {
            return new StaffAccount(member.username(), member.fullName(), member.email(), member.branchCode(), roles);
        }
    }
}
