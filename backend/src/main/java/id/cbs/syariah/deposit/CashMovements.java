package id.cbs.syariah.deposit;

import id.cbs.syariah.deposit.MovementRefusedException.Code;
import id.cbs.syariah.ledger.Ledger;
import id.cbs.syariah.ledger.PostedJournal;
import id.cbs.syariah.ledger.Posting;
import id.cbs.syariah.ledger.PostingAmount;
import id.cbs.syariah.ledger.PostingRejectedException;
import id.cbs.syariah.ledger.TransactionType;
import id.cbs.syariah.security.CurrentStaff;
import id.cbs.syariah.shared.Money;
import java.util.LinkedHashMap;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies cash movements. The account's lock comes first and the ledger's counter last, as in every posting
 * (ADR 0013); what follows the posting only writes rows of the account already locked.
 */
@Service
class CashMovements implements TabunganCash {

    private final JooqAccounts accounts;
    private final JooqMovements movements;
    private final JooqProducts products;
    private final Ledger ledger;
    private final TabunganContext context;

    CashMovements(JooqAccounts accounts, JooqMovements movements, JooqProducts products, Ledger ledger, TabunganContext context) {
        this.accounts = accounts;
        this.movements = movements;
        this.products = products;
        this.ledger = ledger;
        this.context = context;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public MovementResult deposit(CashMovement movement) {
        return move(movement, MovementType.CASH_DEPOSIT, movement.amount());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public MovementResult withdraw(CashMovement movement) {
        return move(movement, MovementType.CASH_WITHDRAWAL, movement.amount().negate());
    }

    private MovementResult move(CashMovement asked, MovementType type, Money amount) {
        context.requireTenant();
        var staff = CurrentStaff.get();
        context.requireInTheirTenant(staff);
        var account = accounts.lock(asked.accountNumber()).orElseThrow(() -> new MovementRefusedException(Code.ACCOUNT_NOT_FOUND));
        // Before the rules: a repeat is answered even when the balance would no longer allow it.
        var earlier = movements.findByKey(asked.idempotencyKey());
        if (earlier.isPresent()) {
            return repeated(earlier.get(), asked, type, amount);
        }
        var balance = account.balance().plus(amount);
        requireAllowed(account, type, asked.amount(), balance);

        PostedJournal posted;
        try {
            posted = ledger.post(posting(asked, account, type));
        } catch (PostingRejectedException e) {
            // Another account's movement may have taken the key while this one waited for the ledger's counter.
            if (movements.findByKey(asked.idempotencyKey()).isPresent()) {
                throw new MovementRefusedException(Code.IDEMPOTENCY_KEY_REUSED);
            }
            throw e;
        }
        if (posted.alreadyPosted()) {
            throw new IllegalStateException("Journal " + posted.number() + " was posted without its movement");
        }
        // Read only now: the ledger holds its counter, so EOD cannot move the date before this commits.
        var today = context.businessDate();
        movements.add(new Movement(account.accountNumber(), movements.nextSequence(account.accountNumber()), type, amount, balance,
                asked.cashBranchCode(), today, context.now(), staff.username(), posted.number(), asked.idempotencyKey(), null));
        var after = new LinkedHashMap<String, Object>();
        after.put("amount", asked.amount());
        after.put("balance", balance);
        after.put("cashBranchCode", asked.cashBranchCode());
        after.put("journalNumber", posted.number());
        context.audit(type == MovementType.CASH_DEPOSIT ? "TABUNGAN_DEPOSITED" : "TABUNGAN_WITHDRAWN", TabunganContext.ACCOUNT_SUBJECT,
                account.accountNumber(), staff, null, after, null);
        return new MovementResult(posted.number(), balance, false);
    }

    private static MovementResult repeated(Movement earlier, CashMovement asked, MovementType type, Money amount) {
        if (!earlier.accountNumber().equals(asked.accountNumber()) || earlier.type() != type || !earlier.amount().equals(amount)
                || !earlier.cashBranchCode().equals(asked.cashBranchCode())) {
            throw new MovementRefusedException(Code.IDEMPOTENCY_KEY_REUSED);
        }
        return new MovementResult(earlier.journalNumber(), earlier.balanceAfter(), true);
    }

    /** The terms are those the account was opened under. */
    private void requireAllowed(Account account, MovementType type, Money amount, Money balance) {
        var terms = products.version(account.productCode(), account.productVersion());
        if (type == MovementType.CASH_WITHDRAWAL) {
            if (balance.compareTo(terms.minimumBalance()) < 0) {
                throw new MovementRefusedException(Code.BELOW_MINIMUM_BALANCE);
            }
        } else if (amount.compareTo(terms.minimumFirstDeposit()) < 0 && !movements.hasDeposit(account.accountNumber())) {
            throw new MovementRefusedException(Code.BELOW_MINIMUM_FIRST_DEPOSIT);
        }
    }

    private static Posting posting(CashMovement asked, Account account, MovementType type) {
        return new Posting(type == MovementType.CASH_DEPOSIT ? TransactionType.TABUNGAN_CASH_DEPOSIT : TransactionType.TABUNGAN_CASH_WITHDRAWAL,
                WadiahSubledger.PRODUCT, asked.idempotencyKey(), account.accountNumber(), List.of(
                        new PostingAmount("CASH", asked.cashBranchCode(), asked.amount()),
                        new PostingAmount("CUSTOMER_ACCOUNT", account.branchCode(), asked.amount())));
    }
}
