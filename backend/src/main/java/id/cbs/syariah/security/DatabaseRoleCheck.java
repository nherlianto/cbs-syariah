package id.cbs.syariah.security;

import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

/**
 * Refuses to start when the application's database login would bypass row-level security
 * (ADR 0008): a superuser, a role with BYPASSRLS, or one that owns tables. Postgres applies forced
 * policies to owners but never to superusers or BYPASSRLS roles, so such a misconfiguration would
 * silently open every tenant's rows to every other.
 */
@Component
class DatabaseRoleCheck implements InitializingBean {

    private final DataSource dataSource;

    DatabaseRoleCheck(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void afterPropertiesSet() throws SQLException {
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement("""
                        select current_user, r.rolsuper, r.rolbypassrls,
                               exists (select from pg_tables t where t.tableowner = current_user
                                       and t.schemaname not in ('pg_catalog', 'information_schema')) as owns_tables
                        from pg_roles r where r.rolname = current_user""");
                var result = statement.executeQuery()) {
            result.next();
            if (result.getBoolean("rolsuper") || result.getBoolean("rolbypassrls") || result.getBoolean("owns_tables")) {
                throw new IllegalStateException("The application connects to the database as " + result.getString(1)
                        + ", which is a superuser, bypasses row-level security, or owns tables; connect as a role"
                        + " that owns no tables (spring.datasource.username) and migrate as the owner (spring.flyway.user)");
            }
        }
    }
}
