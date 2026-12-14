/**
 * Staff authentication: maps Keycloak access tokens to a {@link id.cbs.syariah.security.StaffUser}
 * carrying the staff member's branch and roles. Other modules read the current staff member through
 * {@link id.cbs.syariah.security.CurrentStaff}.
 */
package id.cbs.syariah.security;
