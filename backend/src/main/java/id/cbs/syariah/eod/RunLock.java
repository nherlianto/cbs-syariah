package id.cbs.syariah.eod;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Properties;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.stereotype.Component;

/**
 * Shows that a run is still being worked on. A working run holds a PostgreSQL advisory lock on its id, which
 * the server itself drops when the process or its connection dies, so a slow run is never taken for a dead
 * one. Each lock has a connection of its own outside the pool, so that runs cannot use up the pool.
 */
@Component
class RunLock {

    private static final Logger log = LoggerFactory.getLogger(RunLock.class);

    /** The first key of this application's run locks, to keep them apart from any other advisory lock. */
    private static final int KEY_SPACE = 0x454F44;

    private final JdbcConnectionDetails database;
    private final DSLContext dsl;

    RunLock(JdbcConnectionDetails database, DSLContext dsl) {
        this.database = database;
        this.dsl = dsl;
    }

    /** A lock that is held until it is closed. */
    static final class Held implements AutoCloseable {

        private final Connection connection;

        private Held(Connection connection) {
            this.connection = connection;
        }

        @Override
        public void close() {
            try {
                connection.close();
            } catch (SQLException e) {
                log.warn("Could not close the connection of an EOD run lock", e);
            }
        }
    }

    Held acquire(long runId) {
        var properties = new Properties();
        properties.setProperty("user", database.getUsername());
        properties.setProperty("password", database.getPassword());
        properties.setProperty("ApplicationName", "cbs-syariah EOD run");
        properties.setProperty("tcpKeepAlive", "true");
        Connection connection = null;
        try {
            connection = DriverManager.getConnection(database.getJdbcUrl(), properties);
            try (var statement = connection.createStatement()) {
                // If the machine disappears without closing the connection, the server notices within a minute.
                statement.execute("set tcp_keepalives_idle = 30");
                statement.execute("set tcp_keepalives_interval = 10");
                statement.execute("set tcp_keepalives_count = 3");
            }
            try (var statement = connection.prepareStatement("select pg_try_advisory_lock(?, ?)")) {
                if (!lock(statement, runId)) {
                    throw new IllegalStateException("EOD run " + runId + " is already locked");
                }
            }
            return new Held(connection);
        } catch (SQLException | RuntimeException e) {
            if (connection != null) {
                new Held(connection).close();
            }
            throw e instanceof RuntimeException unchecked ? unchecked
                    : new IllegalStateException("Could not lock the EOD run", e);
        }
    }

    private static boolean lock(PreparedStatement statement, long runId) throws SQLException {
        statement.setInt(1, KEY_SPACE);
        statement.setInt(2, Math.toIntExact(runId));
        try (var result = statement.executeQuery()) {
            result.next();
            return result.getBoolean(1);
        }
    }

    /** Whether somebody is working on the run. Run ids are unique across tenants, so they make a lock's key. */
    boolean isHeld(long runId) {
        return dsl.fetchSingle("""
                select exists (select from pg_locks
                    where locktype = 'advisory' and granted and objsubid = 2 and classid::bigint = {0} and objid::bigint = {1}
                      and database = (select oid from pg_database where datname = current_database()))""",
                DSL.val((long) KEY_SPACE), DSL.val(runId)).get(0, Boolean.class);
    }
}
