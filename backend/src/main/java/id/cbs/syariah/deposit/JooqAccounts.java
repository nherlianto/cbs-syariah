package id.cbs.syariah.deposit;

import id.cbs.syariah.ledger.BranchTotal;
import id.cbs.syariah.ledger.Side;
import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.springframework.stereotype.Repository;

/** The current tenant's accounts (row-level security). Accounts are never removed, and only their balance changes. */
@Repository
class JooqAccounts {

    /** Who asked for and approved an account. */
    record Opening(String maker, String checker, long approvalRequestId, Instant at) {}

    private static final String SELECT =
            "select account_number, cif_number, product_code, product_version, branch_code, opened_on, balance from tabungan_account";

    private final DSLContext dsl;

    JooqAccounts(DSLContext dsl) {
        this.dsl = dsl;
    }

    /** The next number, with the tenant's counter locked until the transaction ends. */
    String nextNumber() {
        // tenant_id defaults to the transaction's tenant.
        dsl.execute("insert into tabungan_counter (last_number) values (0) on conflict (tenant_id) do nothing");
        return AccountNumbers.of(
                dsl.fetchSingle("update tabungan_counter set last_number = last_number + 1 returning last_number").get(0, Long.class));
    }

    void insert(Account a, Opening opening) {
        dsl.execute("insert into tabungan_account (account_number, cif_number, product_code, product_version, branch_code, opened_on,"
                        + " balance, akad_confirmed, maker, checker, approval_request_id, created_at)"
                        + " values (?, ?, ?, ?, ?, ?, ?, true, ?, ?, ?, cast(? as timestamptz))",
                a.accountNumber(), a.cifNumber(), a.productCode(), a.productVersion(), a.branchCode(), a.openedOn(), a.balance().amount(),
                opening.maker(), opening.checker(), opening.approvalRequestId(), OffsetDateTime.ofInstant(opening.at(), ZoneOffset.UTC));
    }

    Optional<Account> find(String accountNumber) {
        return dsl.fetchOptional(SELECT + " where account_number = ?", accountNumber).map(JooqAccounts::toAccount);
    }

    /** As {@link #find}, locked until the transaction ends. Every change of the balance takes this lock first. */
    Optional<Account> lock(String accountNumber) {
        return dsl.fetchOptional(SELECT + " where account_number = ? for update", accountNumber).map(JooqAccounts::toAccount);
    }

    List<Account> ofCustomer(String cifNumber) {
        return dsl.fetch(SELECT + " where cif_number = ? order by account_number", cifNumber).map(JooqAccounts::toAccount);
    }

    void setBalance(String accountNumber, Money balance) {
        dsl.execute("update tabungan_account set balance = ? where account_number = ?", balance.amount(), accountNumber);
    }

    List<BranchTotal> totals() {
        return dsl.fetch("select branch_code, sum(balance) as total from tabungan_account group by branch_code order by branch_code")
                .map(r -> new BranchTotal(r.get("branch_code", String.class), Side.CREDIT, new Money(r.get("total", BigDecimal.class))));
    }

    private static Account toAccount(Record r) {
        return new Account(r.get("account_number", String.class), r.get("cif_number", String.class), r.get("product_code", String.class),
                r.get("product_version", Integer.class), r.get("branch_code", String.class), r.get("opened_on", LocalDate.class),
                new Money(r.get("balance", BigDecimal.class)));
    }
}
