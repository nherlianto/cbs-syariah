package id.cbs.syariah.security;

/**
 * The tenant of the current transaction, for module APIs that need one. Without it their queries
 * would see no rows and answer as if the data did not exist, so they call {@link #require()} first.
 */
@FunctionalInterface
public interface CurrentTenant {

    /**
     * The tenant that row-level security is enforcing in the current transaction.
     *
     * @throws IllegalStateException when no transaction is active, when it has no tenant, or when
     *     this thread's staff member or tenant scope names another tenant
     */
    String require();
}
