package id.cbs.syariah.ledger;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.springframework.stereotype.Repository;

/**
 * Reads the current tenant's chart of accounts and journal templates. Row-level security leaves only
 * the current tenant's rows, so another tenant's templates can never be found.
 */
@Repository
class JooqJournalTemplates {

    private static final Table<Record> GL_ACCOUNT = table("gl_account");
    private static final Table<Record> JOURNAL_TEMPLATE = table("journal_template");
    private static final Table<Record> JOURNAL_TEMPLATE_LINE = table("journal_template_line");
    private static final Field<String> CODE = field("code", String.class);
    private static final Field<String> PURPOSE = field("purpose", String.class);
    private static final Field<String> TRANSACTION_TYPE = field("transaction_type", String.class);
    private static final Field<String> PRODUCT = field("product", String.class);
    private static final Field<Integer> VERSION = field("version", Integer.class);
    private static final Field<LocalDate> EFFECTIVE_FROM = field("effective_from", LocalDate.class);
    private static final Field<String> ROLE = field("role", String.class);
    private static final Field<String> SIDE = field("side", String.class);
    private static final Field<String> GL_ACCOUNT_CODE = field("gl_account_code", String.class);

    private final DSLContext dsl;

    JooqJournalTemplates(DSLContext dsl) {
        this.dsl = dsl;
    }

    /** The version in force on {@code date}: the one with the latest effective date on or before it. */
    Optional<JournalTemplate> inForce(TransactionType transactionType, String product, LocalDate date) {
        return dsl.select(VERSION)
                .from(JOURNAL_TEMPLATE)
                .where(TRANSACTION_TYPE.eq(transactionType.code()))
                .and(PRODUCT.eq(product))
                .and(EFFECTIVE_FROM.le(date))
                .orderBy(EFFECTIVE_FROM.desc())
                .limit(1)
                .fetchOptional(VERSION)
                .map(version -> new JournalTemplate(transactionType.code(), product, version, dsl
                        .select(ROLE, SIDE, GL_ACCOUNT_CODE)
                        .from(JOURNAL_TEMPLATE_LINE)
                        .where(TRANSACTION_TYPE.eq(transactionType.code()))
                        .and(PRODUCT.eq(product))
                        .and(VERSION.eq(version))
                        .fetch(r -> new TemplateLine(r.get(ROLE), Side.valueOf(r.get(SIDE)), r.get(GL_ACCOUNT_CODE)))
                        .stream()
                        .collect(Collectors.toMap(TemplateLine::role, Function.identity()))));
    }

    /** The GL account RAK lines post to, if the tenant has one. */
    Optional<String> rakAccount() {
        return dsl.select(CODE).from(GL_ACCOUNT).where(PURPOSE.eq("RAK")).fetchOptional(CODE);
    }
}
