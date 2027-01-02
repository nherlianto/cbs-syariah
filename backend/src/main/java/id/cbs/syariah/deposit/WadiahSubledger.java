package id.cbs.syariah.deposit;

import id.cbs.syariah.ledger.BranchTotal;
import id.cbs.syariah.ledger.ReversalRefusedException;
import id.cbs.syariah.ledger.ReversedJournal;
import id.cbs.syariah.ledger.SubledgerReversal;
import id.cbs.syariah.ledger.SubledgerTotals;
import id.cbs.syariah.security.CurrentStaff;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the ledger asks of tabungan wadiah: its totals, which EOD compares with the control account, and to undo a
 * movement whose journal is reversed. Every wadiah product of a tenant is part of this one subledger.
 */
@Component
class WadiahSubledger implements SubledgerTotals, SubledgerReversal {

    static final String PRODUCT = "TABUNGAN_WADIAH";

    private final JooqAccounts accounts;
    private final JooqMovements movements;
    private final TabunganContext context;

    WadiahSubledger(JooqAccounts accounts, JooqMovements movements, TabunganContext context) {
        this.accounts = accounts;
        this.movements = movements;
        this.context = context;
    }

    @Override
    public String product() {
        return PRODUCT;
    }

    @Override
    public String name() {
        return PRODUCT;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<BranchTotal> totals() {
        context.requireTenant();
        return accounts.totals();
    }

    /**
     * Adds the opposite movement. It may leave less than the product's minimum, because it corrects a mistake, but
     * never less than zero: a customer who has already taken the money pays it back first (issue #53, C4).
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void undo(ReversedJournal journal) {
        context.requireTenant();
        var found = movements.findByJournal(journal.number());
        if (found.isEmpty()) {
            return;
        }
        var original = found.get();
        var account = accounts.lock(original.accountNumber()).orElseThrow();
        if (movements.isUndone(original)) {
            // A reversal at the same moment got here first. The ledger refuses this one when it looks again.
            return;
        }
        var amount = original.amount().negate();
        var balance = account.balance().plus(amount);
        if (balance.isNegative()) {
            throw new ReversalRefusedException("BALANCE_ALREADY_USED", "The account no longer holds the money that this journal paid in");
        }
        movements.add(new Movement(account.accountNumber(), movements.nextSequence(account.accountNumber()), MovementType.REVERSAL, amount,
                balance, original.cashBranchCode(), journal.businessDate(), context.now(), CurrentStaff.get().username(), null, null,
                original.sequence()));
    }
}
