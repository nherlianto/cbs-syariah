/**
 * Staff authentication and tenant scoping (ADR 0008, ADR 0012). Maps Keycloak access tokens to a
 * {@link id.cbs.syariah.security.StaffUser} carrying the staff member's tenant, branch and roles,
 * or to a {@link id.cbs.syariah.security.PlatformOperator}, who belongs to no tenant and may call
 * only {@code /api/platform/**}. Every transaction is scoped to the staff member's tenant with
 * {@code SET LOCAL app.tenant_id}; work with no login names its tenant by running inside
 * {@link id.cbs.syariah.security.TenantScope}. Other modules read the current staff member through
 * {@link id.cbs.syariah.security.CurrentStaff}, and module APIs that need a tenant start with
 * {@link id.cbs.syariah.security.CurrentTenant#require()}.
 */
package id.cbs.syariah.security;
