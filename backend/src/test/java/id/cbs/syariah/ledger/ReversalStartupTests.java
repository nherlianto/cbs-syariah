package id.cbs.syariah.ledger;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Issue #20, C2: the application refuses to start with a subledger that could not follow a reversal. */
class ReversalStartupTests {

    record Totals(String product) implements SubledgerTotals {
        @Override
        public List<BranchTotal> totals() {
            return List.of();
        }
    }

    record Undoing(String name) implements SubledgerReversal {
        @Override
        public void undo(ReversedJournal journal) {}
    }

    static void start(List<SubledgerReversal> reversals, List<SubledgerTotals> totals) {
        new Reversals(null, null, null, null, null, reversals, totals);
    }

    @Test
    void everyProductWithASubledgerNeedsAReversal() {
        assertThatThrownBy(() -> start(List.of(new Undoing("TABUNGAN_WADIAH")),
                List.of(new Totals("TABUNGAN_WADIAH"), new Totals("TABUNGAN_MUDHARABAH"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("TABUNGAN_MUDHARABAH");
    }

    @Test
    void namesAreUnique() {
        assertThatThrownBy(() -> start(List.of(new Undoing("KAS_TELLER"), new Undoing("KAS_TELLER")), List.of()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("KAS_TELLER");
    }

    @Test
    void aModuleThatIsNoProductMayHaveOneToo() {
        assertThatCode(() -> start(List.of(new Undoing("KAS_TELLER"), new Undoing("TABUNGAN_WADIAH")), List.of(new Totals("TABUNGAN_WADIAH"))))
                .doesNotThrowAnyException();
        assertThatCode(() -> start(List.of(), List.of())).doesNotThrowAnyException();
    }
}
