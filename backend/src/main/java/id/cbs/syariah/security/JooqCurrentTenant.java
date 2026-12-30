package id.cbs.syariah.security;

import org.jooq.DSLContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Asks the database, on the transaction's own connection, so the answer is what row-level security
 * enforces and not what this thread believes. Deliberately not {@code @Transactional}: that would
 * begin a transaction and hide that the caller has none.
 */
@Component
class JooqCurrentTenant implements CurrentTenant {

    private final DSLContext dsl;

    JooqCurrentTenant(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public String require() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("No transaction is active, so there is no current tenant");
        }
        var tenantId = dsl.fetchSingle("select current_tenant_id()").get(0, String.class);
        if (tenantId == null) {
            throw new IllegalStateException("The transaction has no tenant");
        }
        ThreadTenant.find().filter(threadTenant -> !threadTenant.equals(tenantId)).ifPresent(threadTenant -> {
            throw new IllegalStateException("The transaction belongs to tenant " + tenantId
                    + " but this thread acts for " + threadTenant);
        });
        return tenantId;
    }
}
