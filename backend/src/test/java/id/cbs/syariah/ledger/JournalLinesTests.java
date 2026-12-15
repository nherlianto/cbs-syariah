package id.cbs.syariah.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import id.cbs.syariah.shared.Money;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Turning amounts by role into journal lines (ADR 0013): the template decides each role's side and
 * GL account, the journal must balance, and RAK lines balance each branch. Accounts are synthetic.
 */
class JournalLinesTests {

    static final JournalTemplate DEPOSIT = new JournalTemplate("TABUNGAN_CASH_DEPOSIT", "TABUNGAN_WADIAH", 3, Map.of(
            "CASH", new TemplateLine("CASH", Side.DEBIT, "KAS-TELLER"),
            "CUSTOMER_ACCOUNT", new TemplateLine("CUSTOMER_ACCOUNT", Side.CREDIT, "TAB-WADIAH"),
            "ROUNDING", new TemplateLine("ROUNDING", Side.CREDIT, "PEMBULATAN")));
    static final Optional<String> RAK = Optional.of("RAK");

    static PostingAmount amount(String role, String branch, String rupiah) {
        return new PostingAmount(role, branch, Money.of(rupiah));
    }

    @Test
    void eachRoleTakesItsSideAndAccountFromTheTemplateInTheCallersOrder() {
        var lines = JournalLines.build(DEPOSIT, RAK, List.of(
                amount("CUSTOMER_ACCOUNT", "001", "150000.50"),
                amount("CASH", "001", "150000.50")));

        assertThat(lines).extracting(JournalLine::lineNumber, JournalLine::role, JournalLine::glAccountCode,
                        JournalLine::branchCode, JournalLine::side, JournalLine::amount)
                .containsExactly(
                        tuple(1, "CUSTOMER_ACCOUNT", "TAB-WADIAH", "001", Side.CREDIT, Money.of("150000.50")),
                        tuple(2, "CASH", "KAS-TELLER", "001", Side.DEBIT, Money.of("150000.50")));
    }

    @Test
    void aRoleMayBePostedSeveralTimes() {
        var lines = JournalLines.build(DEPOSIT, RAK, List.of(
                amount("CASH", "001", "300"),
                amount("CUSTOMER_ACCOUNT", "001", "100"),
                amount("CUSTOMER_ACCOUNT", "001", "199.99"),
                amount("ROUNDING", "001", "0.01")));

        assertThat(lines).extracting(JournalLine::role).containsExactly("CASH", "CUSTOMER_ACCOUNT", "CUSTOMER_ACCOUNT", "ROUNDING");
    }

    @Test
    void aJournalInOneBranchGetsNoRakLines() {
        var lines = JournalLines.build(DEPOSIT, Optional.empty(), List.of(
                amount("CASH", "002", "100"), amount("CUSTOMER_ACCOUNT", "002", "100")));

        assertThat(lines).extracting(JournalLine::role).doesNotContain(JournalLines.RAK_ROLE);
    }

    /** ADR 0013's example: a customer of branch 001 deposits cash at branch 002. */
    @Test
    void aJournalAcrossBranchesGetsRakLinesThatBalanceEachBranch() {
        var lines = JournalLines.build(DEPOSIT, RAK, List.of(
                amount("CASH", "002", "100000"), amount("CUSTOMER_ACCOUNT", "001", "100000")));

        assertThat(lines).extracting(JournalLine::lineNumber, JournalLine::role, JournalLine::glAccountCode,
                        JournalLine::branchCode, JournalLine::side, JournalLine::amount)
                .containsExactly(
                        tuple(1, "CASH", "KAS-TELLER", "002", Side.DEBIT, Money.of("100000")),
                        tuple(2, "CUSTOMER_ACCOUNT", "TAB-WADIAH", "001", Side.CREDIT, Money.of("100000")),
                        tuple(3, "RAK", "RAK", "001", Side.DEBIT, Money.of("100000")),
                        tuple(4, "RAK", "RAK", "002", Side.CREDIT, Money.of("100000")));
    }

    @Test
    void rakLinesNetEachBranchAcrossThreeBranches() {
        var lines = JournalLines.build(DEPOSIT, RAK, List.of(
                amount("CASH", "001", "70"),
                amount("CASH", "003", "30"),
                amount("CUSTOMER_ACCOUNT", "002", "60"),
                amount("CUSTOMER_ACCOUNT", "003", "40")));

        assertThat(lines).filteredOn(l -> l.role().equals("RAK"))
                .extracting(JournalLine::branchCode, JournalLine::side, JournalLine::amount)
                .containsExactly(
                        tuple("001", Side.CREDIT, Money.of("70")),
                        tuple("002", Side.DEBIT, Money.of("60")),
                        tuple("003", Side.DEBIT, Money.of("10")));
    }

    @Test
    void aBranchThatAlreadyBalancesGetsNoRakLine() {
        var lines = JournalLines.build(DEPOSIT, RAK, List.of(
                amount("CASH", "001", "50"), amount("CUSTOMER_ACCOUNT", "001", "50"),
                amount("CASH", "002", "20"), amount("CUSTOMER_ACCOUNT", "003", "20")));

        assertThat(lines).filteredOn(l -> l.role().equals("RAK")).extracting(JournalLine::branchCode)
                .containsExactly("002", "003");
    }

    @Test
    void anUnbalancedJournalIsRejected() {
        assertThatThrownBy(() -> JournalLines.build(DEPOSIT, RAK, List.of(
                        amount("CASH", "001", "100.00"), amount("CUSTOMER_ACCOUNT", "001", "99.99"))))
                .isInstanceOf(UnbalancedJournalException.class)
                .hasMessageContaining("does not balance");
    }

    @Test
    void aJournalWithOnlyOneSideIsRejectedAsUnbalanced() {
        assertThatThrownBy(() -> JournalLines.build(DEPOSIT, RAK, List.of(amount("CASH", "001", "1"))))
                .isInstanceOf(UnbalancedJournalException.class);
    }

    @Test
    void aRoleTheTemplateDoesNotHaveIsRejected() {
        assertThatThrownBy(() -> JournalLines.build(DEPOSIT, RAK, List.of(
                        amount("CASH", "001", "1"), amount("MARGIN_INCOME", "001", "1"))))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("MARGIN_INCOME");
    }

    @Test
    void theCallerCannotPostRakUnlessTheTemplateHasThatRole() {
        assertThatThrownBy(() -> JournalLines.build(DEPOSIT, RAK, List.of(
                        amount("RAK", "001", "1"), amount("CUSTOMER_ACCOUNT", "001", "1"))))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("RAK");
    }

    @Test
    void aJournalAcrossBranchesIsRejectedWhenTheTenantHasNoRakAccount() {
        assertThatThrownBy(() -> JournalLines.build(DEPOSIT, Optional.empty(), List.of(
                        amount("CASH", "002", "1"), amount("CUSTOMER_ACCOUNT", "001", "1"))))
                .isInstanceOf(PostingRejectedException.class)
                .hasMessageContaining("RAK");
    }
}
