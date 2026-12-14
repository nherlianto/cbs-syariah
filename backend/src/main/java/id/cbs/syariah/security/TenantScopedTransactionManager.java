package id.cbs.syariah.security;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;

/**
 * Scopes every transaction to the caller's tenant (ADR 0008): as each transaction begins it runs
 * {@code SET LOCAL app.tenant_id} with the tenant of the authenticated {@link StaffUser}, which
 * comes from their token's {@code tenant} claim and nowhere else. Row-level security then shows and
 * accepts only that tenant's rows.
 *
 * <p>Without a staff member, as for a Platform Operator or an unauthenticated caller, the setting is
 * cleared, so the transaction sees no tenant rows. The setting is local to the transaction, so it
 * never outlives it on a pooled connection; statements run outside a transaction see no rows either.
 */
final class TenantScopedTransactionManager extends JdbcTransactionManager {

    TenantScopedTransactionManager(DataSource dataSource) {
        super(dataSource);
    }

    @Override
    protected void prepareTransactionalConnection(Connection connection, TransactionDefinition definition)
            throws SQLException {
        super.prepareTransactionalConnection(connection, definition);
        String tenantId = CurrentStaff.find().map(StaffUser::tenantId).orElse("");
        try (var statement = connection.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
            statement.setString(1, tenantId);
            statement.execute();
        }
    }
}
