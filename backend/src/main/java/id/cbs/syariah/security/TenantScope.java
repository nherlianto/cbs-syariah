package id.cbs.syariah.security;

import java.util.Objects;
import java.util.function.Supplier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Runs work that has no logged-in staff member, such as an EOD step, a scheduled job or an event
 * listener on another thread, as one named tenant (ADR 0008). Every transaction begun inside the
 * scope belongs to that tenant.
 *
 * <p>The tenant must come from the system's own data, such as the event being handled, never from
 * request input. Only a thread with no authentication may enter, or a staff member of that same
 * tenant; any other caller, an anonymous web request included, gets {@link AccessDeniedException},
 * and a staff member of another tenant gets {@link IllegalStateException}. This cannot tell where a
 * tenant id came from on a thread that a request handed work to: that is for the caller to ensure.
 *
 * <p>The scope must be entered outside any transaction and does not nest. It ends when the action
 * returns or throws, and work the action hands to another thread does not inherit it.
 */
@Component
public final class TenantScope {

    /** Runs the action with transactions scoped to {@code tenantId} and returns its result. */
    public <T> T callInTenant(String tenantId, Supplier<T> action) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && !(authentication instanceof StaffAuthenticationToken)) {
            throw new AccessDeniedException("Only work with no login, or staff of the tenant, may enter a tenant scope");
        }
        return ThreadTenant.callIn(tenantId, action);
    }

    /**
     * Runs the action as a named process of the system, inside one tenant. Only then can work with no staff
     * member post journals or write audit records, which name {@code actor}. Only a thread with no
     * authentication at all may do this; a staff member acts under their own name.
     */
    public void runAsSystem(String tenantId, SystemActor actor, Runnable action) {
        Objects.requireNonNull(actor, "actor");
        if (SecurityContextHolder.getContext().getAuthentication() != null) {
            throw new AccessDeniedException("Only work with no login may act as the system");
        }
        ThreadTenant.callIn(tenantId, actor, () -> {
            action.run();
            return null;
        });
    }

    /** As {@link #callInTenant}, for an action with no result. */
    public void runInTenant(String tenantId, Runnable action) {
        callInTenant(tenantId, () -> {
            action.run();
            return null;
        });
    }
}
