package id.cbs.syariah.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.shared.Money;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Issue #21, R8: each subledger must equal its control account, in every branch. */
class ControlAccountIntegrationTests extends GlBalancesTest {

    record Subledger(String product, List<BranchTotal> totals) implements SubledgerTotals {}

    static Subledger wadiah(BranchTotal... totals) {
        return new Subledger("TABUNGAN_WADIAH", List.of(totals));
    }

    static BranchTotal credit(String branch, String rupiah) {
        return new BranchTotal(branch, Side.CREDIT, Money.of(rupiah));
    }

    List<ControlAccountMismatch> compare(SubledgerTotals... subledgers) {
        writeSnapshot();
        var gl = new JooqGlBalances(dsl, journals, businessDates, currentTenant, List.of(subledgers));
        return inTransaction(gl::compareControlAccounts);
    }

    static ControlAccountMismatch mismatch(String product, String branch, String account, String subledger, String gl) {
        return new ControlAccountMismatch(product, branch, account, Money.of(subledger), Money.of(gl));
    }

    @Test
    void equalTotalsGiveNoMismatch() {
        deposit("k1", "002", "100.50");
        deposit("k2", "003", "20");

        assertThat(compare(wadiah(credit("002", "100.50"), credit("003", "20"), credit("001", "0")))).isEmpty();
    }

    @Test
    void oneBranchsTotalsAreAddedUp() {
        deposit("k1", "002", "100");

        assertThat(compare(wadiah(credit("002", "60"), credit("002", "40")))).isEmpty();
    }

    /** The tenant's total agrees, so only a comparison by branch finds this. */
    @Test
    void totalsSwappedBetweenBranchesAreFound() {
        deposit("k1", "002", "100");
        deposit("k2", "003", "20");

        assertThat(compare(wadiah(credit("002", "20"), credit("003", "100")))).containsExactly(
                mismatch("TABUNGAN_WADIAH", "002", "210.01", "-20", "-100"),
                mismatch("TABUNGAN_WADIAH", "003", "210.01", "-100", "-20"));
    }

    @Test
    void aBalanceWithNoSubledgerIsAMismatch() {
        deposit("k1", "002", "100");

        assertThat(compare()).containsExactly(mismatch("TABUNGAN_WADIAH", "002", "210.01", "0", "-100"));
    }

    @Test
    void aSubledgerWithNoBalanceOrNoControlAccountIsAMismatch() {
        assertThat(compare(wadiah(credit("002", "5")), new Subledger("PRODUK_UJI", List.of(credit("001", "7"))))).containsExactly(
                mismatch("PRODUK_UJI", "001", null, "-7", "0"),
                mismatch("TABUNGAN_WADIAH", "002", "210.01", "-5", "0"));
    }

    @Test
    void theSideCounts() {
        deposit("k1", "002", "100");

        assertThat(compare(wadiah(new BranchTotal("002", Side.DEBIT, Money.of(100)))))
                .containsExactly(mismatch("TABUNGAN_WADIAH", "002", "210.01", "100", "-100"));
    }

    @Test
    void twoSubledgersForOneProductAreRefusedAtStartup() {
        assertThatThrownBy(() -> new JooqGlBalances(dsl, journals, businessDates, currentTenant, List.of(wadiah(), wadiah())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("TABUNGAN_WADIAH");
    }
}
