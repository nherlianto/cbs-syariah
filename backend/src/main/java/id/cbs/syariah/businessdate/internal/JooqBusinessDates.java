package id.cbs.syariah.businessdate.internal;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.security.CurrentTenant;
import java.time.LocalDate;
import java.util.Optional;
import org.jooq.DSLContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the {@code business_date} table, which holds one row per tenant. Row-level security leaves
 * only the current tenant's row. Without a tenant there would be none, as for a tenant that has not
 * been set up, so {@link #find()} first requires one.
 */
@Component
class JooqBusinessDates implements BusinessDates {

    private final DSLContext dsl;
    private final CurrentTenant currentTenant;

    JooqBusinessDates(DSLContext dsl, CurrentTenant currentTenant) {
        this.dsl = dsl;
        this.currentTenant = currentTenant;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LocalDate> find() {
        currentTenant.require();
        return dsl.select(field("business_date", LocalDate.class))
                .from(table("business_date"))
                .fetchOptional(field("business_date", LocalDate.class));
    }

    /** Overridden so the read runs in a transaction: the default calls {@link #find()} on itself, past the proxy. */
    @Override
    @Transactional(readOnly = true)
    public LocalDate today() {
        return BusinessDates.super.today();
    }
}
