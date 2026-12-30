package id.cbs.syariah.branch.internal;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

import id.cbs.syariah.branch.Branches;
import id.cbs.syariah.security.CurrentTenant;
import org.jooq.DSLContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Reads the {@code branch} table, whose row-level security limits it to the current tenant's branches. */
@Component
class JooqBranches implements Branches {

    private final DSLContext dsl;
    private final CurrentTenant currentTenant;

    JooqBranches(DSLContext dsl, CurrentTenant currentTenant) {
        this.dsl = dsl;
        this.currentTenant = currentTenant;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean exists(String branchCode) {
        currentTenant.require();
        return branchCode != null
                && dsl.fetchExists(table("branch"), field("code", String.class).eq(branchCode));
    }
}
