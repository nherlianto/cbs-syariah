package id.cbs.syariah.security;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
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
 *
 * <p>It also refuses a login that is neither {@value #APPLICATION_ROLE} nor a member of it. The
 * migrations grant table access to {@value #APPLICATION_ROLE}; each environment logs in as that role
 * or as its own login granted membership in it ({@code grant cbs_app to <login>}). Any other login
 * would start and then fail every query with "permission denied".
 */
@Component
class DatabaseRoleCheck implements InitializingBean {

    /** The role the migrations grant table access to. */
    static final String APPLICATION_ROLE = "cbs_app";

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
                                       and pg_has_role(current_user, n.nspowner, 'MEMBER')) as owns_schema,
                               -- USAGE, not MEMBER: the login must hold the role's grants without SET ROLE,
                               -- which a NOINHERIT member does not.
                               exists (select from pg_roles r where r.rolname = ?
                                       and pg_has_role(current_user, r.oid, 'USAGE')) as has_grants""");
                var result = query(statement)) {
            result.next();
            if (result.getBoolean("bypasses") || result.getBoolean("owns_relations")
                    || result.getBoolean("owns_functions") || result.getBoolean("owns_schema")) {
                throw new IllegalStateException("The application connects to the database as " + result.getString(1)
                        + ", which is a superuser, bypasses row-level security, or owns tables; connect as a role"
                        + " that owns no tables (spring.datasource.username) and migrate as the owner (spring.flyway.user)");
            }
            if (!result.getBoolean("has_grants")) {
                throw new IllegalStateException("The application connects to the database as " + result.getString(1)
                        + ", which is not " + APPLICATION_ROLE + " or a member of it, so it has no access to the tables;"
                        + " run: grant " + APPLICATION_ROLE + " to " + result.getString(1));
            }
        }
    }

    private static ResultSet query(PreparedStatement statement) throws SQLException {
        statement.setString(1, APPLICATION_ROLE);
        return statement.executeQuery();
    }
}
