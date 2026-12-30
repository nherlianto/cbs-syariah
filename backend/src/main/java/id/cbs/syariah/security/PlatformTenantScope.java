package id.cbs.syariah.security;

import java.util.function.Supplier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Lets a Platform Operator's request act inside one named tenant, for onboarding that tenant
 * (ADR 0012: the Platform Operator creates a tenant's first two HQ Staff Members). Transactions
 * begun inside {@link #callInTenant} are scoped to that tenant, as a staff member's would be.
 *
 * <p>Only a request authenticated as a Platform Operator may enter the scope; a staff member's
 * tenant always comes from their own token. The scope must be entered outside any transaction, so
 * a transaction never changes tenant midway, and it does not nest.
 */
@Component
public final class PlatformTenantScope {

    /** Runs the action with transactions scoped to {@code tenantId}; see the class comment for who may. */
    public <T> T callInTenant(String tenantId, Supplier<T> action) {
        if (!(SecurityContextHolder.getContext().getAuthentication() instanceof PlatformOperatorAuthenticationToken)) {
            throw new AccessDeniedException("Only a Platform Operator may act inside a named tenant");
        }
        return ThreadTenant.callIn(tenantId, action);
    }
}
