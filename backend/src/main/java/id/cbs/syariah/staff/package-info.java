/**
 * The staff directory: the bank's record of each staff member (username, name, email, branch,
 * status), managed by HQ. Login and roles stay in Keycloak; the username matches the Keycloak
 * username. There are no passwords here. HQ's changes are applied only after approval (ADR 0011).
 */
package id.cbs.syariah.staff;
