package id.cbs.syariah.ledger;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.springframework.stereotype.Repository;

/**
 * Writes the current tenant's journals and takes their numbers. It only inserts journals and lines:
 * they are append-only, and the application's role has no UPDATE or DELETE grant on them.
 */
@Repository
class JooqJournals {

    private static final Table<Record> JOURNAL = table("journal");
    private static final Table<Record> JOURNAL_LINE = table("journal_line");
    private static final Table<Record> JOURNAL_COUNTER = table("journal_counter");
    private static final Field<String> TENANT_ID = field("tenant_id", String.class);
    private static final Field<Long> LAST_NUMBER = field("last_number", Long.class);
    private static final Field<Long> NUMBER = field("number", Long.class);
    private static final Field<LocalDate> BUSINESS_DATE = field("business_date", LocalDate.class);
    private static final Field<OffsetDateTime> POSTED_AT = field("posted_at", OffsetDateTime.class);
    private static final Field<String> TRANSACTION_TYPE = field("transaction_type", String.class);
    private static final Field<String> PRODUCT = field("product", String.class);
    private static final Field<Integer> TEMPLATE_VERSION = field("template_version", Integer.class);
    private static final Field<String> IDEMPOTENCY_KEY = field("idempotency_key", String.class);
    private static final Field<String> REFERENCE = field("reference", String.class);
    private static final Field<String> POSTED_BY = field("posted_by", String.class);
    private static final Field<String> POSTED_BY_KIND = field("posted_by_kind", String.class);
    private static final Field<Integer> LINE_COUNT = field("line_count", Integer.class);
    private static final Field<Long> JOURNAL_NUMBER = field("journal_number", Long.class);
    private static final Field<Integer> LINE_NUMBER = field("line_number", Integer.class);
    private static final Field<String> ROLE = field("role", String.class);
    private static final Field<String> GL_ACCOUNT_CODE = field("gl_account_code", String.class);
    private static final Field<String> BRANCH_CODE = field("branch_code", String.class);
    private static final Field<String> SIDE = field("side", String.class);
    private static final Field<BigDecimal> AMOUNT = field("amount", BigDecimal.class);
    private static final Field<Boolean> ADDED_BY_LEDGER = field("added_by_ledger", Boolean.class);

    /** What identifies a posting, to tell a retry from a different posting that reuses its key. */
    record SavedJournal(long number, String transactionType, String product, String reference, List<PostedLine> lines) {}

    /** A posted line's role, branch and amount, in line order, and whether the ledger added it. */
    record PostedLine(String role, String branchCode, BigDecimal amount, boolean addedByLedger) {}

    /** A journal to insert, with its lines. */
    record NewJournal(
            long number, LocalDate businessDate, Instant postedAt, JournalTemplate template, String idempotencyKey,
            String reference, String postedBy, boolean postedBySystem, List<JournalLine> lines) {}

    private final DSLContext dsl;

    JooqJournals(DSLContext dsl) {
        this.dsl = dsl;
    }

    Optional<SavedJournal> findByIdempotencyKey(String idempotencyKey) {
        return dsl.select(NUMBER, TRANSACTION_TYPE, PRODUCT, REFERENCE)
                .from(JOURNAL)
                .where(IDEMPOTENCY_KEY.eq(idempotencyKey))
                .fetchOptional(r -> new SavedJournal(r.get(NUMBER), r.get(TRANSACTION_TYPE), r.get(PRODUCT), r.get(REFERENCE),
                        dsl.select(ROLE, BRANCH_CODE, AMOUNT, ADDED_BY_LEDGER)
                                .from(JOURNAL_LINE)
                                .where(JOURNAL_NUMBER.eq(r.get(NUMBER)))
                                .orderBy(LINE_NUMBER)
                                .fetch(l -> new PostedLine(l.get(ROLE), l.get(BRANCH_CODE), l.get(AMOUNT), l.get(ADDED_BY_LEDGER)))));
    }

    /**
     * The tenant's last journal number, with its counter row locked until the transaction ends, so
     * that no other posting of the tenant can take a number meanwhile. The row is created, at 0, the
     * first time.
     */
    long lockCounter() {
        // tenant_id defaults to the transaction's tenant.
        dsl.insertInto(JOURNAL_COUNTER).set(LAST_NUMBER, 0L).onConflict(TENANT_ID).doNothing().execute();
        return dsl.select(LAST_NUMBER)
                .from(JOURNAL_COUNTER)
                .where(TENANT_ID.eq(field("current_tenant_id()", String.class)))
                .forUpdate()
                .fetchSingle(LAST_NUMBER);
    }

    /**
     * Posts journal {@code number} as the reversal of {@code original}: a copy of its rows, with each line on the
     * opposite side. The caller holds the counter, whose last number is the one before.
     */
    void insertReversal(long number, long original, LocalDate businessDate, Instant postedAt, String postedBy) {
        dsl.update(JOURNAL_COUNTER)
                .set(LAST_NUMBER, number)
                .where(TENANT_ID.eq(field("current_tenant_id()", String.class)))
                .execute();
        dsl.execute("insert into journal (number, business_date, posted_at, transaction_type, product, template_version,"
                + " idempotency_key, reference, posted_by, posted_by_kind, line_count, reverses)"
                + " select ?, cast(? as date), cast(? as timestamptz), transaction_type, product, template_version, ?, reference, ?, 'STAFF', line_count, number"
                + " from journal where number = ?", number, businessDate, OffsetDateTime.ofInstant(postedAt, ZoneOffset.UTC),
                Posting.REVERSAL_KEY_PREFIX + original, postedBy, original);
        // One statement, as in insert(), so the database compares the whole journal with its original once.
        dsl.execute("insert into journal_line (journal_number, line_number, role, gl_account_code, branch_code, side, amount,"
                + " added_by_ledger)"
                + " select ?, line_number, role, gl_account_code, branch_code, case side when 'DEBIT' then 'CREDIT' else 'DEBIT' end,"
                + " amount, added_by_ledger from journal_line where journal_number = ?", number, original);
    }

    /** Advances the counter to the journal's number and inserts the journal, then all its lines in one statement. */
    void insert(NewJournal journal) {
        dsl.update(JOURNAL_COUNTER)
                .set(LAST_NUMBER, journal.number())
                .where(TENANT_ID.eq(field("current_tenant_id()", String.class)))
                .execute();
        dsl.insertInto(JOURNAL)
                .set(NUMBER, journal.number())
                .set(BUSINESS_DATE, journal.businessDate())
                .set(POSTED_AT, OffsetDateTime.ofInstant(journal.postedAt(), ZoneOffset.UTC))
                .set(TRANSACTION_TYPE, journal.template().transactionType())
                .set(PRODUCT, journal.template().product())
                .set(TEMPLATE_VERSION, journal.template().version())
                .set(IDEMPOTENCY_KEY, journal.idempotencyKey())
                .set(REFERENCE, journal.reference())
                .set(POSTED_BY, journal.postedBy())
                .set(POSTED_BY_KIND, journal.postedBySystem() ? "SYSTEM" : "STAFF")
                .set(LINE_COUNT, journal.lines().size())
                .execute();
        // One statement, so the database checks the whole journal once (journal_line_balanced).
        var insert = dsl.insertInto(JOURNAL_LINE, JOURNAL_NUMBER, LINE_NUMBER, ROLE, GL_ACCOUNT_CODE, BRANCH_CODE, SIDE, AMOUNT,
                ADDED_BY_LEDGER);
        for (var line : journal.lines()) {
            insert = insert.values(journal.number(), line.lineNumber(), line.role(), line.glAccountCode(), line.branchCode(),
                    line.side().name(), line.amount().amount(), line.addedByLedger());
        }
        insert.execute();
    }
}
