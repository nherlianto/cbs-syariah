package id.cbs.syariah.security;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;

/**
 * Scopes every transaction to one tenant (ADR 0008): as each transaction begins it runs
 * {@code SET LOCAL app.tenant_id} with the thread's tenant. That is the tenant of the authenticated
 * {@link StaffUser}, from their token's {@code tenant} claim, or the one named by the enclosing
 * tenant scope. Row-level security then shows and accepts only that tenant's rows. If the staff
 * member and the scope name different tenants, {@link IllegalStateException} is thrown and no
 * transaction begins.
 *
 * <p>Without either, as for a Platform Operator outside {@link PlatformTenantScope}, the setting is
 * cleared, so the transaction sees no tenant rows. The setting is local to the transaction, so it
 * never outlives it on a pooled connection; statements run outside a transaction see no rows either.
 */
final class TenantScopedTransactionManager extends JdbcTransactionManager {

    TenantScopedTransactionManager(DataSource dataSource) {
        super(dataSource);
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        // Throws here if the thread names two tenants, before a connection is taken: anything thrown
        // inside super.doBegin reaches the caller as CannotCreateTransactionException.
        ThreadTenant.find();
        super.doBegin(transaction, definition);
    }

    @Override
    protected void prepareTransactionalConnection(Connection connection, TransactionDefinition definition)
            throws SQLException {
        super.prepareTransactionalConnection(connection, definition);
        String tenantId = ThreadTenant.find().orElse("");
        try (var statement = connection.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
            statement.setString(1, tenantId);
            statement.execute();
        }
    }
}
