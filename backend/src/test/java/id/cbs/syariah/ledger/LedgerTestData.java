package id.cbs.syariah.ledger;

import id.cbs.syariah.TestDatabase;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDate;
import org.springframework.core.io.ClassPathResource;

/**
 * Arranges ledger test data as the table owner: tenants with branches and a business date, and the
 * synthetic chart of accounts and journal templates from the dev seed, which is synthetic and not
 * for production. Journals are append-only, so {@link #reset} clears them with TRUNCATE, the owner's
 * only way.
 */
public final class LedgerTestData {

    /** The dev seed that holds the synthetic chart of accounts and templates; tests load the same file. */
    public static final String SYNTHETIC_SEED = "db/dev/R__dev_seed_ledger.sql";
    static final String TENANTS_PLACEHOLDER = "${synthetic_ledger_tenants}";

    private LedgerTestData() {}

    /** Removes every journal, balance snapshot and EOD run of every tenant, and the given tenants' counters, templates, control accounts, accounts, branches and dates. */
    public static void reset(String... tenants) {
        var owner = TestDatabase.SHARED.owner();
        owner.execute("truncate journal_line, journal, gl_balance_snapshot, eod_run");
        for (var tenant : tenants) {
            owner.execute("delete from journal_counter where tenant_id = ?", tenant);
            owner.execute("delete from journal_template_line where tenant_id = ?", tenant);
            owner.execute("delete from journal_template where tenant_id = ?", tenant);
            owner.execute("delete from control_account where tenant_id = ?", tenant);
            owner.execute("delete from gl_account where tenant_id = ?", tenant);
            owner.execute("delete from branch where tenant_id = ?", tenant);
            owner.execute("delete from business_date where tenant_id = ?", tenant);
        }
    }

    /** A tenant with branches 001, 002 and 003, the given business date, and the synthetic COA and templates. */
    public static void tenant(String tenant, LocalDate businessDate) {
        var owner = TestDatabase.SHARED.owner();
        owner.execute("insert into business_date (tenant_id, business_date) values (?, ?)", tenant, businessDate);
        owner.execute("insert into branch (tenant_id, code, name) values (?, '001', 'Kantor Pusat'), (?, '002', 'Cabang Satu'),"
                + " (?, '003', 'Cabang Dua')", tenant, tenant, tenant);
        loadSyntheticLedger(tenant);
    }

    /** Runs the synthetic seed for these tenants, exactly as the dev profile's Flyway runs it for the dev tenants. */
    public static void loadSyntheticLedger(String... tenants) {
        String sql;
        try {
            sql = new ClassPathResource(SYNTHETIC_SEED).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!sql.contains(TENANTS_PLACEHOLDER)) {
            throw new IllegalStateException(SYNTHETIC_SEED + " no longer takes " + TENANTS_PLACEHOLDER);
        }
        // Plain JDBC: jOOQ's plain SQL templating would read the seed's braces and question marks.
        try (var connection = TestDatabase.SHARED.ownerDataSource().getConnection();
                var statement = connection.createStatement()) {
            statement.execute(sql.replace(TENANTS_PLACEHOLDER, String.join(",", tenants)));
        } catch (SQLException e) {
            throw new IllegalStateException("Could not load the synthetic ledger", e);
        }
    }
}
