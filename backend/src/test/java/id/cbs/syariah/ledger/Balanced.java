package id.cbs.syariah.ledger;

import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;

/** Generates balanced amounts by role: debit-role amounts, and credit-role amounts of the same total. */
final class Balanced {

    private Balanced() {}

    static Arbitrary<List<PostingAmount>> amounts(List<String> debitRoles, List<String> creditRoles, List<String> branches) {
        var debitSen = Arbitraries.longs().between(1, 1_000_000_000_000L).list().ofMinSize(1).ofMaxSize(5);
        var creditWeights = Arbitraries.integers().between(1, 1000).list().ofMinSize(1).ofMaxSize(5);
        var roleAndBranch = Combinators.combine(Arbitraries.of(debitRoles), Arbitraries.of(creditRoles), Arbitraries.of(branches),
                        Arbitraries.of(branches))
                .as((debitRole, creditRole, debitBranch, creditBranch) -> List.of(debitRole, creditRole, debitBranch, creditBranch))
                .list().ofSize(10);
        return Combinators.combine(debitSen, creditWeights, roleAndBranch)
                .as(Balanced::build)
                .flatMap(amounts -> Arbitraries.shuffle(amounts));
    }

    private static List<PostingAmount> build(List<Long> debitSen, List<Integer> creditWeights, List<List<String>> picks) {
        var amounts = new ArrayList<PostingAmount>();
        long total = 0;
        for (int i = 0; i < debitSen.size(); i++) {
            total += debitSen.get(i);
            amounts.add(new PostingAmount(picks.get(i).get(0), picks.get(i).get(2), sen(debitSen.get(i))));
        }
        var parts = split(total, creditWeights);
        for (int i = 0; i < parts.size(); i++) {
            amounts.add(new PostingAmount(picks.get(5 + i).get(1), picks.get(5 + i).get(3), sen(parts.get(i))));
        }
        return amounts;
    }

    /** Splits a total in sen by weight into positive parts that add up to it exactly. */
    static List<Long> split(long total, List<Integer> weights) {
        if (total < weights.size()) {
            return List.of(total);
        }
        long weightSum = weights.stream().mapToLong(Integer::longValue).sum();
        var parts = new ArrayList<Long>();
        long assigned = 0;
        for (int i = 0; i < weights.size() - 1; i++) {
            long part = Math.max(1, BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(weights.get(i)))
                    .divideToIntegralValue(BigDecimal.valueOf(weightSum)).longValue());
            // Leave at least one sen for each part still to come.
            part = Math.min(part, total - assigned - (weights.size() - 1 - i));
            parts.add(part);
            assigned += part;
        }
        parts.add(total - assigned);
        return parts;
    }

    private static Money sen(long sen) {
        return new Money(BigDecimal.valueOf(sen, 2));
    }
}
