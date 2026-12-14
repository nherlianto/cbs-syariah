package id.cbs.syariah;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A Postgres container set up like production (ADR 0008): Flyway migrates as the container's
 * user, who owns the tables, and the application connects as {@value #APP_ROLE}, which does not.
 *
 * <p>Register it on a Spring test with
 * {@code @DynamicPropertySource static void database(DynamicPropertyRegistry r) { TestDatabase.SHARED.register(r); }}.
 */
public final class TestDatabase {

    public static final String APP_ROLE = "cbs_app";

    /** One container for every test class that runs the standard migrations. */
    public static final TestDatabase SHARED = new TestDatabase();

    private final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private final String appPassword = UUID.randomUUID().toString();
    private DSLContext owner;

    public TestDatabase() {
        postgres.start();
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                var statement = connection.createStatement()) {
            // A login role with no privileges of its own; migration V4 grants it table access.
            statement.execute("create role " + APP_ROLE + " login password '" + appPassword + "'");
        } catch (SQLException e) {
            throw new IllegalStateException("Could not create the application role", e);
        }
    }

    public void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", () -> APP_ROLE);
        registry.add("spring.datasource.password", () -> appPassword);
        registry.add("spring.flyway.url", postgres::getJdbcUrl);
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
    }

    /** The role Flyway migrates as, which owns the tables. */
    public String ownerRole() {
        return postgres.getUsername();
    }

    /**
     * A connection as the table owner. It is a superuser and so bypasses row-level security: use it
     * only to arrange and clean up test data, never to check what the application can see.
     */
    public synchronized DSLContext owner() {
        if (owner == null) {
            owner = DSL.using(ownerDataSource(), SQLDialect.POSTGRES);
        }
        return owner;
    }

    /** Connections as the table owner; see {@link #owner()}. */
    public DataSource ownerDataSource() {
        return dataSource(postgres.getUsername(), postgres.getPassword());
    }

    /** Connections to this database as any role. */
    public DataSource dataSource(String username, String password) {
        return new DriverManagerDataSource(postgres.getJdbcUrl(), username, password);
    }
}
