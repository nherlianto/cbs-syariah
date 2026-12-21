package id.cbs.syariah.security;

import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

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

    private static final ThreadLocal<String> TENANT = new ThreadLocal<>();

    /** Runs the action with transactions scoped to {@code tenantId}; see the class comment for who may. */
    public <T> T callInTenant(String tenantId, Supplier<T> action) {
        if (!(SecurityContextHolder.getContext().getAuthentication() instanceof PlatformOperatorAuthenticationToken)) {
            throw new AccessDeniedException("Only a Platform Operator may act inside a named tenant");
        }
        if (tenantId == null || !StaffTokenValidator.TENANT_ID.matcher(tenantId).matches()) {
            throw new IllegalArgumentException("Not a tenant id");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The tenant scope must be entered outside a transaction");
        }
        if (TENANT.get() != null) {
            throw new IllegalStateException("The tenant scope does not nest");
        }
        TENANT.set(tenantId);
        try {
            return action.get();
        } finally {
            TENANT.remove();
        }
    }

    /** The tenant of the enclosing scope, for {@link TenantScopedTransactionManager}. */
    static Optional<String> current() {
        return Optional.ofNullable(TENANT.get());
    }
}
