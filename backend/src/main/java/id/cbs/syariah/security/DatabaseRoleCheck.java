package id.cbs.syariah.security;

import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

/**
 * Refuses to start when the application's database login would bypass row-level security
 * (ADR 0008): a superuser, a role with BYPASSRLS, or one that owns tables, functions or the public
 * schema, whether directly or through a role it is a member of. Postgres applies forced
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
        // pg_has_role(..., 'MEMBER') covers the role itself and every role it can SET ROLE to.
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement("""
                        select current_user,
                               exists (select from pg_roles r where (r.rolsuper or r.rolbypassrls)
                                       and pg_has_role(current_user, r.oid, 'MEMBER')) as bypasses,
                               exists (select from pg_class c join pg_namespace n on n.oid = c.relnamespace
                                       where n.nspname not in ('pg_catalog', 'information_schema')
                                         and n.nspname not like 'pg\\_toast%'
                                         and pg_has_role(current_user, c.relowner, 'MEMBER')) as owns_relations,
                               exists (select from pg_proc p join pg_namespace n on n.oid = p.pronamespace
                                       where n.nspname not in ('pg_catalog', 'information_schema')
                                         and pg_has_role(current_user, p.proowner, 'MEMBER')) as owns_functions,
                               exists (select from pg_namespace n where n.nspname = 'public'
                                       and pg_has_role(current_user, n.nspowner, 'MEMBER')) as owns_schema""");
                var result = statement.executeQuery()) {
            result.next();
            if (result.getBoolean("bypasses") || result.getBoolean("owns_relations")
                    || result.getBoolean("owns_functions") || result.getBoolean("owns_schema")) {
                throw new IllegalStateException("The application connects to the database as " + result.getString(1)
                        + ", which is a superuser, bypasses row-level security, or owns tables; connect as a role"
                        + " that owns no tables (spring.datasource.username) and migrate as the owner (spring.flyway.user)");
            }
        }
    }
}
