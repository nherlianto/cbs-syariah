package id.cbs.syariah;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * V4 recreates the pre-tenancy tables. It may only do so while they hold nothing but the defaults
 * V1 and V2 insert (one business date and branch 001); anything else would be lost, so the
 * migration stops and says to reset the database instead.
 */
class TenancyMigrationTests {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static {
        POSTGRES.start();
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    String url;
    DSLContext db;

    /** A fresh database per test, migrated as far as V3: the single-bank schema before tenancy. */
    @BeforeEach
    void databaseAtV3() throws SQLException {
        var name = "m" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.createStatement()) {
            statement.execute("create database " + name);
        }
        url = POSTGRES.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + name + "$1");
        flyway("3").migrate();
        db = DSL.using(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        assertThat(db.fetchCount(DSL.table("branch"))).as("V2's default branch").isEqualTo(1);
    }

    Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    @Test
    void migratesADatabaseThatHoldsOnlyTheDefaultRows() {
        assertThatCode(() -> flyway("latest").migrate()).doesNotThrowAnyException();
        assertThat(db.fetchCount(DSL.table("branch"))).isZero();
    }

    @Test
    void stopsRatherThanDeleteStaffDirectoryEntries() {
        db.execute("""
                insert into staff_member (username, full_name, email, branch_code, status, created_at, updated_at)
                values ('staf.uji01', 'Staf Uji', 'staf.uji01@example.test', '001', 'ACTIVE', now(), now())""");

        assertThatThrownBy(() -> flyway("latest").migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("staff_member")
                .hasMessageContaining("reset");
        assertThat(db.fetchCount(DSL.table("staff_member"))).as("nothing was dropped").isEqualTo(1);
    }

    @Test
    void stopsRatherThanDeleteBranchesBeyondTheDefault() {
        db.execute("insert into branch (code, name) values ('002', 'Cabang Uji')");

        assertThatThrownBy(() -> flyway("latest").migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("branch")
                .hasMessageContaining("reset");
        assertThat(db.fetchCount(DSL.table("branch"))).as("nothing was dropped").isEqualTo(2);
    }

    /** Issue #21, R19: what was there before EOD had an actor of its own was done by people. */
    @Test
    void journalsAndAuditRecordsFromBeforeEodKeepTheirMeaning() {
        flyway("12").migrate();
        db.execute("""
                do $$ begin
                    perform set_config('app.tenant_id', 'ujim', true);
                    insert into branch (tenant_id, code, name) values ('ujim', '001', 'Pusat');
                    insert into gl_account (tenant_id, code, name) values ('ujim', '101.02', 'Kas'), ('ujim', '210.01', 'Tabungan');
                    insert into journal_template (tenant_id, transaction_type, product, version, effective_from)
                        values ('ujim', 'UJI', 'UJI', 1, date '2000-01-01');
                    insert into journal (tenant_id, number, business_date, posted_at, transaction_type, product, template_version,
                                         idempotency_key, reference, posted_by, line_count)
                        values ('ujim', 1, date '2020-01-02', now(), 'UJI', 'UJI', 1, 'k', 'r', 'ujim.teller', 2);
                    insert into journal_line (tenant_id, journal_number, line_number, role, side, gl_account_code, branch_code, amount)
                        values ('ujim', 1, 1, 'CASH', 'DEBIT', '101.02', '001', 5), ('ujim', 1, 2, 'ACC', 'CREDIT', '210.01', '001', 5);
                    insert into audit_record (tenant_id, username, actor_kind, branch_code, business_date, occurred_at, action, subject_type)
                        values ('ujim', 'ujim.teller', 'STAFF', '001', date '2020-01-02', now(), 'UJI', 'UJI');
                end $$""");

        flyway("latest").migrate();

        assertThat(db.fetchValue("select posted_by_kind from journal")).isEqualTo("STAFF");
        assertThat(db.fetchValue("select actor_kind from audit_record")).isEqualTo("STAFF");
    }
}
