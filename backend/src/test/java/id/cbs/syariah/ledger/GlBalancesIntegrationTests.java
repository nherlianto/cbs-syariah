package id.cbs.syariah.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/** Issue #21, R7, R14 and R15: GL balances, and the snapshots a closed date keeps for good. */
class GlBalancesIntegrationTests extends GlBalancesTest {

    // R7

    @Test
    void aSnapshotHoldsEveryAccountInEveryBranchWithRak() {
        deposit("k1", "002", "1000.50");
        // Cash at branch 002 for an account at 003: RAK balances each branch.
        post(TransactionType.TABUNGAN_CASH_DEPOSIT, "k2", "002", "003", "200");

        writeSnapshot();

        assertThat(snapshot(DAY_1)).isEqualTo(Map.of(
                "101.02 002", "1200.50",
                "210.01 002", "-1000.50",
                "190.01 002", "-200.00",
                "190.01 003", "200.00",
                "210.01 003", "-200.00"));
    }

    @Test
    void aBalanceBackAtZeroIsKeptAsZero() {
        deposit("k1", "002", "75");
        post(TransactionType.TABUNGAN_CASH_WITHDRAWAL, "k2", "002", "002", "75");

        writeSnapshot();

        assertThat(snapshot(DAY_1)).isEqualTo(Map.of("101.02 002", "0.00", "210.01 002", "0.00"));
    }

    @Test
    void aLaterDayBuildsOnTheOneBefore() {
        deposit("k1", "002", "100");
        closeAndOpen(DAY_2);
        deposit("k2", "001", "30");
        closeAndOpen(DAY_3);
        // A day with no postings keeps every balance.
        writeSnapshot();

        var expected = Map.of("101.02 002", "100.00", "210.01 002", "-100.00", "101.02 001", "30.00", "210.01 001", "-30.00");
        assertThat(snapshot(DAY_2)).isEqualTo(expected);
        assertThat(snapshot(DAY_3)).isEqualTo(expected);
        assertThat(snapshot(DAY_1)).isEqualTo(Map.of("101.02 002", "100.00", "210.01 002", "-100.00"));
    }

    @Test
    void writingASnapshotAgainReplacesIt() {
        deposit("k1", "002", "100");
        writeSnapshot();
        deposit("k2", "002", "5");
        writeSnapshot();

        assertThat(snapshot(DAY_1)).isEqualTo(Map.of("101.02 002", "105.00", "210.01 002", "-105.00"));
    }

    // R14

    @Test
    void currentBalancesIncludeWhatWasPostedSinceTheLastClosing() {
        assertThat(current()).isEmpty();
        deposit("k1", "002", "100");
        assertThat(current()).isEqualTo(Map.of("101.02 002", "100.00", "210.01 002", "-100.00"));
        closeAndOpen(DAY_2);
        assertThat(current()).isEqualTo(Map.of("101.02 002", "100.00", "210.01 002", "-100.00"));
        deposit("k2", "002", "1.25");
        assertThat(current()).isEqualTo(Map.of("101.02 002", "101.25", "210.01 002", "-101.25"));
    }

    @Test
    void currentBalancesIgnoreTheSnapshotAFailedRunLeft() {
        deposit("k1", "002", "100");
        writeSnapshot();
        deposit("k2", "002", "1");

        assertThat(current()).isEqualTo(Map.of("101.02 002", "101.00", "210.01 002", "-101.00"));
    }

    // R15

    @Test
    void aClosedDatesSnapshotCannotChange() {
        deposit("k1", "002", "100");
        closeAndOpen(DAY_2);
        var closed = snapshot(DAY_1);

        for (var sql : List.of(
                "insert into gl_balance_snapshot (business_date, gl_account_code, branch_code, balance) values (date '2020-01-03', '210.01', '001', 1)",
                "update gl_balance_snapshot set balance = 1 where business_date = date '2020-01-03'",
                "delete from gl_balance_snapshot where business_date = date '2020-01-03'")) {
            assertThatThrownBy(() -> inTransaction(() -> dsl.execute(sql))).as("application: %s", sql)
                    .isInstanceOf(DataAccessException.class);
        }
        // Not even as the owner, whom no grant stops.
        for (var sql : List.of(
                "insert into gl_balance_snapshot (tenant_id, business_date, gl_account_code, branch_code, balance)"
                        + " values ('ujlg', date '2020-01-03', '210.01', '001', 1)",
                "update gl_balance_snapshot set balance = 1 where tenant_id = 'ujlg'",
                "delete from gl_balance_snapshot where tenant_id = 'ujlg'")) {
            assertThatThrownBy(() -> owner.execute(sql)).as("owner: %s", sql)
                    .hasMessageContaining("only be written for the current business date");
        }
        // Nor by making the closed date the current one again.
        assertThatThrownBy(() -> inTransaction(() -> dsl.execute("update business_date set business_date = date '2020-01-03'")))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("only move forward");
        assertThat(snapshot(DAY_1)).isEqualTo(closed);
    }
}
