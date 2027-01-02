package id.cbs.syariah.businessdate.internal;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.security.CurrentTenant;
import java.time.LocalDate;
import java.util.Optional;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The {@code business_date} table, of which row-level security leaves the current tenant's only row. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class JooqClosingDay implements ClosingDay {

    private static final Table<Record> BUSINESS_DATE_TABLE = table("business_date");
    private static final Field<LocalDate> BUSINESS_DATE = field("business_date", LocalDate.class);
    private static final Field<Boolean> EOD_RUNNING = field("eod_running", Boolean.class);

    private final DSLContext dsl;
    private final CurrentTenant currentTenant;

    JooqClosingDay(DSLContext dsl, CurrentTenant currentTenant) {
        this.dsl = dsl;
        this.currentTenant = currentTenant;
    }

    @Override
    public Day current() {
        currentTenant.require();
        return day(dsl.select(BUSINESS_DATE, EOD_RUNNING).from(BUSINESS_DATE_TABLE).fetchOptional());
    }

    @Override
    public Day lock() {
        currentTenant.require();
        return day(dsl.select(BUSINESS_DATE, EOD_RUNNING).from(BUSINESS_DATE_TABLE).forUpdate().fetchOptional());
    }

    @Override
    public void hold() {
        currentTenant.require();
        dsl.update(BUSINESS_DATE_TABLE).set(EOD_RUNNING, true).execute();
    }

    @Override
    public void release() {
        currentTenant.require();
        dsl.update(BUSINESS_DATE_TABLE).set(EOD_RUNNING, false).execute();
    }

    @Override
    public void advance(LocalDate next) {
        currentTenant.require();
        int advanced = dsl.update(BUSINESS_DATE_TABLE)
                .set(BUSINESS_DATE, next)
                .set(EOD_RUNNING, false)
                .where(BUSINESS_DATE.lt(next))
                .execute();
        if (advanced != 1) {
            throw new IllegalStateException("The business date can only move forward");
        }
    }

    private static Day day(Optional<? extends Record> row) {
        return row.map(r -> new Day(r.get(BUSINESS_DATE), r.get(EOD_RUNNING)))
                .orElseThrow(() -> new IllegalStateException("There is no business date for the current tenant"));
    }
}
