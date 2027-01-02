package id.cbs.syariah.deposit;

import id.cbs.syariah.approval.ApprovalConflictException;
import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.shared.Money;
import id.cbs.syariah.shariagovernance.DpsApproval;
import id.cbs.syariah.shariagovernance.DpsApprovals;
import id.cbs.syariah.shariagovernance.NewDpsApproval;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The tenant's tabungan wadiah products. A version takes effect when a DPS member approves it, and never changes. */
@Service
class Products {

    private static final String VERSION = "version";

    private final JooqProducts products;
    private final DpsApprovals dpsApprovals;
    private final TabunganContext context;

    Products(JooqProducts products, DpsApprovals dpsApprovals, TabunganContext context) {
        this.products = products;
        this.dpsApprovals = dpsApprovals;
        this.context = context;
    }

    /** The version in force of each product. Products hold no customer data, so looking at them is not audited. */
    @Transactional(readOnly = true)
    List<ProductView> inForce() {
        context.requireTenant();
        return products.inForce().stream().map(this::view).toList();
    }

    /** What a request about the product shows: the version in force, or {@code null}, beside the one asked for. */
    Map<String, Object> current(String code) {
        return products.inForce(code).map(p -> {
            var approval = approvalOf(p);
            return values(p.code(), p.version(), p.name(), p.minimumFirstDeposit(), p.minimumBalance(), approval.fatwa(),
                    approval.opinionNumber(), approval.opinionDate());
        }).orElse(null);
    }

    static Map<String, Object> asked(ProductSubmission s, Map<String, Object> current, LocalDate opinionDate) {
        return values(s.code(), current == null ? 1 : versionOf(current) + 1, s.name(), new Money(s.minimumFirstDeposit()),
                new Money(s.minimumBalance()), s.fatwa(), s.opinionNumber(), opinionDate);
    }

    /** Records the DPS approval and the version it approves, unless another version took effect since. */
    @Transactional(propagation = Propagation.MANDATORY)
    void activate(ApprovalRequest request, StaffUser member) {
        context.requireInTheirTenant(member);
        var after = request.after();
        var code = (String) after.get("code");
        var version = versionOf(after);
        if (products.inForce(code).map(ProductVersion::version).orElse(0) != version - 1) {
            throw new ApprovalConflictException("RECORD_CHANGED", "The product has changed since this was asked for");
        }
        long approval = dpsApprovals.record(new NewDpsApproval(TabunganContext.PRODUCT_SUBJECT, code + " v" + version,
                (String) after.get("fatwa"), (String) after.get("opinionNumber"), LocalDate.parse((String) after.get("opinionDate")),
                request.id()), member);
        products.insert(new ProductVersion(code, version, (String) after.get("name"), Money.of((String) after.get("minimumFirstDeposit")),
                Money.of((String) after.get("minimumBalance")), approval));
        context.audit("TABUNGAN_PRODUCT_ACTIVATED", TabunganContext.PRODUCT_SUBJECT, code, member, request.before(), after, request.id());
    }

    ProductView view(ProductVersion product) {
        return ProductView.of(product, approvalOf(product));
    }

    /** The database lets no version exist without one. */
    private DpsApproval approvalOf(ProductVersion product) {
        return dpsApprovals.find(product.dpsApprovalId()).orElseThrow();
    }

    private static int versionOf(Map<String, Object> values) {
        return ((Number) values.get(VERSION)).intValue();
    }

    private static Map<String, Object> values(String code, int version, String name, Money minimumFirstDeposit, Money minimumBalance,
            String fatwa, String opinionNumber, LocalDate opinionDate) {
        var values = new LinkedHashMap<String, Object>();
        values.put("code", code);
        values.put(VERSION, version);
        values.put("name", name);
        values.put("akad", "WADIAH");
        values.put("minimumFirstDeposit", minimumFirstDeposit.amount().toPlainString());
        values.put("minimumBalance", minimumBalance.amount().toPlainString());
        values.put("fatwa", fatwa);
        values.put("opinionNumber", opinionNumber);
        values.put("opinionDate", opinionDate.toString());
        return values;
    }
}
