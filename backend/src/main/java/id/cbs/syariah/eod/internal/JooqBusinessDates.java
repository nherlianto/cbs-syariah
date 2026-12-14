package id.cbs.syariah.eod.internal;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

import id.cbs.syariah.eod.BusinessDates;
import java.time.LocalDate;
import org.jooq.DSLContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the {@code business_date} table, which holds one row per tenant. Row-level security leaves
 * only the current tenant's row, so without a tenant there is none and {@link #today()} throws
 * {@link IllegalStateException}.
 */
@Component
class JooqBusinessDates implements BusinessDates {

    private final DSLContext dsl;

    JooqBusinessDates(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    @Transactional(readOnly = true)
    public LocalDate today() {
        return dsl.select(field("business_date", LocalDate.class))
                .from(table("business_date"))
                .fetchOptional(field("business_date", LocalDate.class))
                .orElseThrow(() -> new IllegalStateException("There is no business date for the current tenant"));
    }
}
