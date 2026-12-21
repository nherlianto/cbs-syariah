package id.cbs.syariah.ledger;

import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Turns a posting's amounts by role into journal lines (ADR 0013). This is pure: it reads nothing
 * and writes nothing, so a rejection here leaves no trace.
 */
final class JournalLines {

    /** The role of the lines the ledger adds so that each branch balances. */
    static final String RAK_ROLE = "RAK";

    private JournalLines() {}

    /**
     * The caller's amounts as lines, in their order, each with its role's side and GL account from the
     * template; then, when the lines fall in more than one branch, one RAK line per unbalanced branch,
     * in branch code order, that balances that branch.
     *
     * @param rakAccount the tenant's RAK GL account, if it has one
     * @throws PostingRejectedException when a role is not in the template, or RAK is needed and there
     *     is no RAK account
     * @throws UnbalancedJournalException when debits do not equal credits
     */
    static List<JournalLine> build(JournalTemplate template, Optional<String> rakAccount, List<PostingAmount> amounts) {
        var lines = new ArrayList<JournalLine>(amounts.size() + 2);
        // Net (debits minus credits) of each branch, in branch code order.
        var netByBranch = new TreeMap<String, BigDecimal>();
        for (var amount : amounts) {
            var templateLine = template.linesByRole().get(amount.role());
            if (templateLine == null) {
                throw new PostingRejectedException("Role " + amount.role() + " is not in the journal template for "
                        + template.transactionType() + " " + template.product() + " version " + template.version());
            }
            lines.add(new JournalLine(lines.size() + 1, amount.role(), templateLine.glAccountCode(), amount.branchCode(),
                    templateLine.side(), amount.amount(), false));
            var signed = templateLine.side() == Side.DEBIT ? amount.amount().amount() : amount.amount().amount().negate();
            netByBranch.merge(amount.branchCode(), signed, BigDecimal::add);
        }
        var net = netByBranch.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (net.signum() != 0) {
            throw new UnbalancedJournalException("The journal for " + template.transactionType() + " " + template.product()
                    + " does not balance: debits do not equal credits");
        }
        if (netByBranch.size() > 1 && netByBranch.values().stream().anyMatch(n -> n.signum() != 0)) {
            var rak = rakAccount.orElseThrow(() -> new PostingRejectedException(
                    "The journal falls in more than one branch, and the tenant has no RAK account"));
            netByBranch.forEach((branch, branchNet) -> {
                if (branchNet.signum() != 0) {
                    // A branch with more debits gets a RAK credit, one with more credits a RAK debit.
                    var side = branchNet.signum() > 0 ? Side.CREDIT : Side.DEBIT;
                    lines.add(new JournalLine(lines.size() + 1, RAK_ROLE, rak, branch, side, new Money(branchNet.abs()), true));
                }
            });
        }
        return List.copyOf(lines);
    }
}
