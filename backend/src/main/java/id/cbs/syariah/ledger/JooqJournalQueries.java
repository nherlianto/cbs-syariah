package id.cbs.syariah.ledger;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.springframework.stereotype.Repository;

/**
 * Reads the current tenant's journals for inquiry. Row-level security leaves only the current
 * tenant's rows; a branch, when given, further limits which lines are visible, and a journal with no
 * visible line is not found at all.
 */
@Repository
class JooqJournalQueries {

    private static final Table<Record> J = table(name("journal")).as("j");
    private static final Table<Record> L = table(name("journal_line")).as("l");
    private static final Table<Record> A = table(name("gl_account")).as("a");

    private static final Field<String> J_TENANT_ID = field(name("j", "tenant_id"), String.class);
    private static final Field<Long> J_NUMBER = field(name("j", "number"), Long.class);
    private static final Field<LocalDate> J_BUSINESS_DATE = field(name("j", "business_date"), LocalDate.class);
    private static final Field<OffsetDateTime> J_POSTED_AT = field(name("j", "posted_at"), OffsetDateTime.class);
    private static final Field<String> J_TRANSACTION_TYPE = field(name("j", "transaction_type"), String.class);
    private static final Field<String> J_PRODUCT = field(name("j", "product"), String.class);
    private static final Field<Integer> J_TEMPLATE_VERSION = field(name("j", "template_version"), Integer.class);
    private static final Field<String> J_REFERENCE = field(name("j", "reference"), String.class);
    private static final Field<String> J_POSTED_BY = field(name("j", "posted_by"), String.class);
    private static final Field<String> J_POSTED_BY_KIND = field(name("j", "posted_by_kind"), String.class);

    private static final Field<Long> J_REVERSES = field(name("j", "reverses"), Long.class);
    private static final Field<Long> J_REVERSED_BY = field("(select r.number from journal r"
            + " where r.tenant_id = j.tenant_id and r.reverses = j.number)", Long.class).as("reversed_by");

    private static final Field<String> L_TENANT_ID = field(name("l", "tenant_id"), String.class);
    private static final Field<Long> L_JOURNAL_NUMBER = field(name("l", "journal_number"), Long.class);
    private static final Field<Integer> L_LINE_NUMBER = field(name("l", "line_number"), Integer.class);
    private static final Field<String> L_ROLE = field(name("l", "role"), String.class);
    private static final Field<String> L_GL_ACCOUNT_CODE = field(name("l", "gl_account_code"), String.class);
    private static final Field<String> L_BRANCH_CODE = field(name("l", "branch_code"), String.class);
    private static final Field<String> L_SIDE = field(name("l", "side"), String.class);
    private static final Field<BigDecimal> L_AMOUNT = field(name("l", "amount"), BigDecimal.class);

    private static final Field<String> A_TENANT_ID = field(name("a", "tenant_id"), String.class);
    private static final Field<String> A_CODE = field(name("a", "code"), String.class);
    private static final Field<String> A_NAME = field(name("a", "name"), String.class);

    private final DSLContext dsl;

    JooqJournalQueries(DSLContext dsl) {
        this.dsl = dsl;
    }

    /**
     * A page of journals matching the query, newest first, each with its visible lines.
     *
     * @param branchCode the only branch whose lines are visible, or {@code null} for every branch
     */
    JournalPage findPage(JournalQuery query, String branchCode, int page, int size) {
        Condition condition = noCondition();
        if (query.from() != null) {
            condition = condition.and(J_BUSINESS_DATE.ge(query.from()));
        }
        if (query.to() != null) {
            condition = condition.and(J_BUSINESS_DATE.le(query.to()));
        }
        if (query.reference() != null) {
            condition = condition.and(J_REFERENCE.eq(query.reference()));
        }
        Condition lineCondition = visibleTo(branchCode);
        if (query.glAccount() != null) {
            lineCondition = lineCondition.and(L_GL_ACCOUNT_CODE.eq(query.glAccount()));
        }
        condition = condition.and(org.jooq.impl.DSL.exists(selectOne().from(L)
                .where(L_TENANT_ID.eq(J_TENANT_ID)).and(L_JOURNAL_NUMBER.eq(J_NUMBER)).and(lineCondition)));

        long total = dsl.fetchCount(dsl.select(J_NUMBER).from(J).where(condition));
        var journals = dsl.select(J_NUMBER, J_BUSINESS_DATE, J_POSTED_AT, J_TRANSACTION_TYPE, J_PRODUCT, J_TEMPLATE_VERSION,
                        J_REFERENCE, J_POSTED_BY, J_POSTED_BY_KIND, J_REVERSES, J_REVERSED_BY)
                .from(J)
                .where(condition)
                .orderBy(J_NUMBER.desc())
                .limit(size)
                .offset((long) page * size)
                .fetch(JooqJournalQueries::toJournal);
        var lines = visibleLines(journals.stream().map(JournalView::number).toList(), branchCode);
        var content = journals.stream()
                .map(j -> j.withLines(lines.getOrDefault(j.number(), List.of())))
                .toList();
        return new JournalPage(content, page, size, total);
    }

    /**
     * The journal with its visible lines, or empty when it does not exist or has no visible line.
     *
     * @param branchCode the only branch whose lines are visible, or {@code null} for every branch
     */
    Optional<JournalView> find(long number, String branchCode) {
        var lines = visibleLines(List.of(number), branchCode).getOrDefault(number, List.of());
        if (lines.isEmpty()) {
            return Optional.empty();
        }
        return dsl.select(J_NUMBER, J_BUSINESS_DATE, J_POSTED_AT, J_TRANSACTION_TYPE, J_PRODUCT, J_TEMPLATE_VERSION,
                        J_REFERENCE, J_POSTED_BY, J_POSTED_BY_KIND, J_REVERSES, J_REVERSED_BY)
                .from(J)
                .where(J_NUMBER.eq(number))
                .fetchOptional(JooqJournalQueries::toJournal)
                .map(j -> j.withLines(lines));
    }

    private Map<Long, List<JournalView.Line>> visibleLines(Collection<Long> numbers, String branchCode) {
        if (numbers.isEmpty()) {
            return Map.of();
        }
        return dsl.select(L_JOURNAL_NUMBER, L_LINE_NUMBER, L_ROLE, L_GL_ACCOUNT_CODE, A_NAME, L_BRANCH_CODE, L_SIDE, L_AMOUNT)
                .from(L)
                .join(A).on(A_TENANT_ID.eq(L_TENANT_ID)).and(A_CODE.eq(L_GL_ACCOUNT_CODE))
                .where(L_JOURNAL_NUMBER.in(numbers))
                .and(visibleTo(branchCode))
                .orderBy(L_JOURNAL_NUMBER, L_LINE_NUMBER)
                .fetch()
                .stream()
                .collect(Collectors.groupingBy(r -> r.get(L_JOURNAL_NUMBER), Collectors.mapping(
                        r -> new JournalView.Line(r.get(L_LINE_NUMBER), r.get(L_ROLE), r.get(L_GL_ACCOUNT_CODE), r.get(A_NAME),
                                r.get(L_BRANCH_CODE), r.get(L_SIDE), r.get(L_AMOUNT)),
                        Collectors.toList())));
    }

    private static Condition visibleTo(String branchCode) {
        return branchCode == null ? noCondition() : L_BRANCH_CODE.eq(branchCode);
    }

    private static JournalView toJournal(Record r) {
        return new JournalView(r.get(J_NUMBER), r.get(J_BUSINESS_DATE), r.get(J_POSTED_AT).toInstant(), r.get(J_TRANSACTION_TYPE),
                r.get(J_PRODUCT), r.get(J_TEMPLATE_VERSION), r.get(J_REFERENCE), r.get(J_POSTED_BY),
                r.get(J_POSTED_BY_KIND), r.get(J_REVERSES), r.get(J_REVERSED_BY), List.of());
    }
}
