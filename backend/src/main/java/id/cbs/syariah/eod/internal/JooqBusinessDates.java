package id.cbs.syariah.eod.internal;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

import id.cbs.syariah.eod.BusinessDates;
import java.time.LocalDate;
import org.jooq.DSLContext;
import org.springframework.stereotype.Component;

@Component
class JooqBusinessDates implements BusinessDates {

    private final DSLContext dsl;

    JooqBusinessDates(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public LocalDate today() {
        return dsl.select(field("business_date", LocalDate.class))
                .from(table("business_date"))
                .fetchSingle()
                .value1();
    }
}
