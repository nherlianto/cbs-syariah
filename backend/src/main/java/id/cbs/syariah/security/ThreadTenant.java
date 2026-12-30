package id.cbs.syariah.security;

import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The tenant this thread acts for: that of its staff member, or the one named by the enclosing
 * tenant scope. Every scope shares the one holder here, so none nests inside another. The scopes
 * decide who may enter; this class checks the rest.
 */
final class ThreadTenant {

    /** Not inheritable: work handed to another thread must name its tenant again. */
    private static final ThreadLocal<String> EXPLICIT = new ThreadLocal<>();

    private ThreadTenant() {}

    /**
     * The thread's tenant, or empty when it has none.
     *
     * @throws IllegalStateException when the staff member belongs to a tenant other than the scope's
     */
    static Optional<String> find() {
        var staffTenant = CurrentStaff.find().map(StaffUser::tenantId);
        var explicit = Optional.ofNullable(EXPLICIT.get());
        if (staffTenant.isPresent() && explicit.isPresent()) {
            requireSame(staffTenant.get(), explicit.get());
        }
        return staffTenant.or(() -> explicit);
    }

    /** Runs the action with {@code tenantId} as the thread's explicit tenant, and clears it afterwards. */
    static <T> T callIn(String tenantId, Supplier<T> action) {
        if (tenantId == null || !StaffTokenValidator.TENANT_ID.matcher(tenantId).matches()) {
            throw new IllegalArgumentException("Not a tenant id");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The tenant scope must be entered outside a transaction");
        }
        if (EXPLICIT.get() != null) {
            throw new IllegalStateException("The tenant scope does not nest");
        }
        CurrentStaff.find().ifPresent(staff -> requireSame(staff.tenantId(), tenantId));
        EXPLICIT.set(tenantId);
        try {
            return action.get();
        } finally {
            EXPLICIT.remove();
        }
    }

    private static void requireSame(String staffTenant, String explicitTenant) {
        if (!staffTenant.equals(explicitTenant)) {
            throw new IllegalStateException("The staff member belongs to tenant " + staffTenant
                    + " but the tenant scope is " + explicitTenant);
        }
    }
}
