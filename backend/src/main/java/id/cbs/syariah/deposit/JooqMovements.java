package id.cbs.syariah.deposit;

import static org.jooq.impl.DSL.condition;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.springframework.stereotype.Repository;

/** The movements of the current tenant's accounts (row-level security). They are only added. */
@Repository
class JooqMovements {

    private static final String SELECT = "select * from tabungan_movement";

    private final DSLContext dsl;
    private final JooqAccounts accounts;

    JooqMovements(DSLContext dsl, JooqAccounts accounts) {
        this.dsl = dsl;
        this.accounts = accounts;
    }

    Optional<Movement> findByKey(String idempotencyKey) {
        return dsl.fetchOptional(SELECT + " where idempotency_key = ?", idempotencyKey).map(JooqMovements::toMovement);
    }

    Optional<Movement> findByJournal(long journalNumber) {
        return dsl.fetchOptional(SELECT + " where journal_number = ?", journalNumber).map(JooqMovements::toMovement);
    }

    boolean isUndone(Movement movement) {
        return dsl.fetchExists(table("tabungan_movement"),
                condition("account_number = ? and reverses = ?", movement.accountNumber(), movement.sequence()));
    }

    /** Whether the account has a deposit that was not undone. */
    boolean hasDeposit(String accountNumber) {
        return dsl.fetchExists(table("tabungan_movement m"), condition("m.account_number = ? and m.type = 'CASH_DEPOSIT' and not exists"
                + " (select 1 from tabungan_movement r where r.account_number = m.account_number and r.reverses = m.sequence)", accountNumber));
    }

    int nextSequence(String accountNumber) {
        return dsl.fetchSingle("select coalesce(max(sequence), 0) + 1 from tabungan_movement where account_number = ?", accountNumber)
                .get(0, Integer.class);
    }

    /** Adds the movement and sets the account's balance to what it leaves. The caller holds the account's lock. */
    void add(Movement m) {
        dsl.execute("insert into tabungan_movement (account_number, sequence, type, amount, balance_after, cash_branch_code, business_date,"
                        + " occurred_at, made_by, journal_number, idempotency_key, reverses)"
                        + " values (?, ?, ?, ?, ?, ?, ?, cast(? as timestamptz), ?, cast(? as bigint), ?, cast(? as integer))",
                m.accountNumber(), m.sequence(), m.type().name(), m.amount().amount(), m.balanceAfter().amount(), m.cashBranchCode(),
                m.businessDate(), OffsetDateTime.ofInstant(m.occurredAt(), ZoneOffset.UTC), m.madeBy(), m.journalNumber(),
                m.idempotencyKey(), m.reverses());
        accounts.setBalance(m.accountNumber(), m.balanceAfter());
    }

    /** Newest first. {@code from} and {@code to} are inclusive and may be {@code null}. */
    List<Movement> page(String accountNumber, LocalDate from, LocalDate to, int page, int size) {
        return dsl.selectFrom(table("tabungan_movement")).where(matching(accountNumber, from, to))
                .orderBy(field("sequence").desc()).limit(size).offset((long) page * size).fetch(JooqMovements::toMovement);
    }

    long count(String accountNumber, LocalDate from, LocalDate to) {
        return dsl.fetchCount(table("tabungan_movement"), matching(accountNumber, from, to));
    }

    private static Condition matching(String accountNumber, LocalDate from, LocalDate to) {
        var matching = condition("account_number = ?", accountNumber);
        if (from != null) {
            matching = matching.and("business_date >= ?", from);
        }
        if (to != null) {
            matching = matching.and("business_date <= ?", to);
        }
        return matching;
    }

    private static Movement toMovement(Record r) {
        return new Movement(r.get("account_number", String.class), r.get("sequence", Integer.class),
                MovementType.valueOf(r.get("type", String.class)), new Money(r.get("amount", BigDecimal.class)),
                new Money(r.get("balance_after", BigDecimal.class)), r.get("cash_branch_code", String.class),
                r.get("business_date", LocalDate.class), r.get("occurred_at", OffsetDateTime.class).toInstant(),
                r.get("made_by", String.class), r.get("journal_number", Long.class), r.get("idempotency_key", String.class),
                r.get("reverses", Integer.class));
    }
}
