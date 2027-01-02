package id.cbs.syariah.deposit;

import id.cbs.syariah.customer.RiskLevel;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import java.util.Set;

/** The kinds of Approval Request about tabungan. Who may check depends on the kind alone (ADR 0011). */
enum TabunganKind {
    /** The DPS itself decides on a product (issue #53, C2). */
    TABUNGAN_PRODUCT(StaffRole.DPS),
    TABUNGAN_OPEN(StaffRole.SUPERVISOR, StaffRole.HQ),
    /** For a customer at {@link RiskLevel#HIGH}, as for the CIF itself (C3). */
    TABUNGAN_OPEN_HIGH_RISK(StaffRole.HQ);

    private final Set<StaffRole> checkers;

    TabunganKind(StaffRole... checkers) {
        this.checkers = Set.of(checkers);
    }

    static TabunganKind forOpening(RiskLevel riskLevel) {
        return riskLevel == RiskLevel.HIGH ? TABUNGAN_OPEN_HIGH_RISK : TABUNGAN_OPEN;
    }

    /** The approval module adds the branch rule. */
    boolean mayBeCheckedBy(StaffUser staff) {
        return checkers.stream().anyMatch(staff::hasRole);
    }
}
