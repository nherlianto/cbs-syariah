package id.cbs.syariah.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Assume;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Ledger invariants on journal building, without a database: whatever amounts a caller posts, an
 * accepted journal balances overall and within each branch, and an unbalanced one is rejected.
 */
class JournalLinesProperties {

    static final List<String> BRANCHES = List.of("001", "002", "003", "004");

    /** Two debit and two credit roles, so lines of both sides come from several roles. */
    static final JournalTemplate TEMPLATE = new JournalTemplate("UJI_TRANSAKSI", "UJI_PRODUK", 1, Map.of(
            "D1", new TemplateLine("D1", Side.DEBIT, "GL-D1"),
            "D2", new TemplateLine("D2", Side.DEBIT, "GL-D2"),
            "C1", new TemplateLine("C1", Side.CREDIT, "GL-C1"),
            "C2", new TemplateLine("C2", Side.CREDIT, "GL-C2")));

    static BigDecimal net(List<JournalLine> lines) {
        return lines.stream()
                .map(l -> l.side() == Side.DEBIT ? l.amount().amount() : l.amount().amount().negate())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static BigDecimal total(List<PostingAmount> amounts) {
        return amounts.stream().map(a -> a.amount().amount()).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Property(tries = 500)
    void anyAcceptedJournalBalancesOverallAndWithinEachBranch(@ForAll("balanced") List<PostingAmount> amounts) {
        var lines = JournalLines.build(TEMPLATE, Optional.of("GL-RAK"), amounts);

        assertThat(net(lines)).isEqualByComparingTo(BigDecimal.ZERO);
        var byBranch = lines.stream().collect(Collectors.groupingBy(JournalLine::branchCode));
        byBranch.forEach((branch, branchLines) ->
                assertThat(net(branchLines)).as("branch %s", branch).isEqualByComparingTo(BigDecimal.ZERO));
    }

    @Property(tries = 500)
    void theCallersAmountsAreKeptAsTheyAreAndOnlyRakIsAdded(@ForAll("balanced") List<PostingAmount> amounts) {
        var lines = JournalLines.build(TEMPLATE, Optional.of("GL-RAK"), amounts);

        var callerLines = lines.subList(0, amounts.size());
        for (int i = 0; i < amounts.size(); i++) {
            var line = callerLines.get(i);
            var amount = amounts.get(i);
            var templateLine = TEMPLATE.linesByRole().get(amount.role());
            assertThat(line.role()).isEqualTo(amount.role());
            assertThat(line.branchCode()).isEqualTo(amount.branchCode());
            assertThat(line.amount()).isEqualTo(amount.amount());
            assertThat(line.side()).isEqualTo(templateLine.side());
            assertThat(line.glAccountCode()).isEqualTo(templateLine.glAccountCode());
        }
        var added = lines.subList(amounts.size(), lines.size());
        assertThat(added).allSatisfy(l -> {
            assertThat(l.role()).isEqualTo(JournalLines.RAK_ROLE);
            assertThat(l.glAccountCode()).isEqualTo("GL-RAK");
            assertThat(l.amount().isNegative() || l.amount().isZero()).isFalse();
        });
        // At most one RAK line per branch, and none at all when every line is in one branch.
        assertThat(added).extracting(JournalLine::branchCode).doesNotHaveDuplicates();
        if (amounts.stream().map(PostingAmount::branchCode).distinct().count() == 1) {
            assertThat(added).isEmpty();
        }
        assertThat(lines).extracting(JournalLine::lineNumber)
                .containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, lines.size()).boxed().toList());
    }

    @Property(tries = 500)
    void anyUnbalancedJournalIsRejected(
            @ForAll("debits") List<PostingAmount> debits, @ForAll("credits") List<PostingAmount> credits) {
        Assume.that(total(debits).compareTo(total(credits)) != 0);
        var amounts = new java.util.ArrayList<>(debits);
        amounts.addAll(credits);

        assertThatThrownBy(() -> JournalLines.build(TEMPLATE, Optional.of("GL-RAK"), amounts))
                .isInstanceOf(UnbalancedJournalException.class);
    }

    static Arbitrary<Money> money() {
        // Up to 10 billion rupiah a line, in sen.
        return Arbitraries.longs().between(1, 1_000_000_000_000L).map(sen -> new Money(BigDecimal.valueOf(sen, 2)));
    }

    static Arbitrary<PostingAmount> amountIn(List<String> roles) {
        return Combinators.combine(Arbitraries.of(roles), Arbitraries.of(BRANCHES), money()).as(PostingAmount::new);
    }

    @Provide
    Arbitrary<List<PostingAmount>> debits() {
        return amountIn(List.of("D1", "D2")).list().ofMinSize(1).ofMaxSize(6);
    }

    @Provide
    Arbitrary<List<PostingAmount>> credits() {
        return amountIn(List.of("C1", "C2")).list().ofMinSize(1).ofMaxSize(6);
    }

    /** Debits in any branches, and credits that split the same total over any branches, shuffled. */
    @Provide
    Arbitrary<List<PostingAmount>> balanced() {
        return Balanced.amounts(List.of("D1", "D2"), List.of("C1", "C2"), BRANCHES);
    }
}
