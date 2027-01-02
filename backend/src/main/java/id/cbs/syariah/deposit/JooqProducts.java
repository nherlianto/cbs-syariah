package id.cbs.syariah.deposit;

import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.springframework.stereotype.Repository;

/** The current tenant's tabungan wadiah products (row-level security). Versions are only added. */
@Repository
class JooqProducts {

    private static final String SELECT = "select product_code, version, name, minimum_first_deposit, minimum_balance, dps_approval_id"
            + " from tabungan_product_version p";
    private static final String IN_FORCE =
            " version = (select max(l.version) from tabungan_product_version l where l.product_code = p.product_code)";

    private final DSLContext dsl;

    JooqProducts(DSLContext dsl) {
        this.dsl = dsl;
    }

    List<ProductVersion> inForce() {
        return dsl.fetch(SELECT + " where" + IN_FORCE + " order by product_code").map(JooqProducts::toVersion);
    }

    Optional<ProductVersion> inForce(String code) {
        return dsl.fetchOptional(SELECT + " where product_code = ? and" + IN_FORCE, code).map(JooqProducts::toVersion);
    }

    ProductVersion version(String code, int version) {
        return toVersion(dsl.fetchSingle(SELECT + " where product_code = ? and version = ?", code, version));
    }

    void insert(ProductVersion p) {
        dsl.execute("insert into tabungan_product_version (product_code, version, name, akad, minimum_first_deposit, minimum_balance,"
                        + " dps_approval_id) values (?, ?, ?, 'WADIAH', ?, ?, ?)",
                p.code(), p.version(), p.name(), p.minimumFirstDeposit().amount(), p.minimumBalance().amount(), p.dpsApprovalId());
    }

    private static ProductVersion toVersion(Record r) {
        return new ProductVersion(r.get("product_code", String.class), r.get("version", Integer.class), r.get("name", String.class),
                new Money(r.get("minimum_first_deposit", BigDecimal.class)), new Money(r.get("minimum_balance", BigDecimal.class)),
                r.get("dps_approval_id", Long.class));
    }
}
