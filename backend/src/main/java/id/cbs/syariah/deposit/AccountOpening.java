package id.cbs.syariah.deposit;

import id.cbs.syariah.approval.ApprovalConflictException;
import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.customer.CustomerSummary;
import id.cbs.syariah.customer.Customers;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.shared.Money;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Opens the account that an approved request asks for. */
@Service
class AccountOpening {

    static final String AKAD_CONFIRMED = "akadConfirmed";

    private final Customers customers;
    private final JooqProducts products;
    private final JooqAccounts accounts;
    private final TabunganContext context;

    AccountOpening(Customers customers, JooqProducts products, JooqAccounts accounts, TabunganContext context) {
        this.customers = customers;
        this.products = products;
        this.accounts = accounts;
        this.context = context;
    }

    /** What the checker sees, and what {@link #open} checks again. */
    static Map<String, Object> asked(CustomerSummary customer, ProductVersion product) {
        var values = new LinkedHashMap<String, Object>();
        values.put("cifNumber", customer.cifNumber());
        values.put("fullName", customer.fullName());
        values.put("customerType", customer.customerType().name());
        values.put("riskLevel", customer.riskLevel().name());
        values.put("branchCode", customer.homeBranchCode());
        values.put("productCode", product.code());
        values.put("productVersion", product.version());
        values.put("productName", product.name());
        values.put("minimumFirstDeposit", product.minimumFirstDeposit().amount().toPlainString());
        values.put("minimumBalance", product.minimumBalance().amount().toPlainString());
        values.put(AKAD_CONFIRMED, true);
        return values;
    }

    /** @throws ApprovalConflictException when the product has a newer version, or the checker may not decide on the customer's present risk level */
    @Transactional(propagation = Propagation.MANDATORY)
    void open(ApprovalRequest request, StaffUser checker) {
        context.requireInTheirTenant(checker);
        var asked = request.after();
        var customer = customers.find((String) asked.get("cifNumber")).orElseThrow(AccountOpening::changed);
        if (!TabunganKind.forOpening(customer.riskLevel()).mayBeCheckedBy(checker)) {
            throw new ApprovalConflictException("RISK_LEVEL_CHANGED", "The customer's risk level is now high, so only HQ may approve");
        }
        int version = ((Number) asked.get("productVersion")).intValue();
        var product = products.inForce((String) asked.get("productCode")).filter(p -> p.version() == version)
                .orElseThrow(AccountOpening::changed);

        var account = new Account(accounts.nextNumber(), customer.cifNumber(), product.code(), product.version(), customer.homeBranchCode(),
                context.businessDate(), Money.ZERO);
        accounts.insert(account, new JooqAccounts.Opening(request.maker(), checker.username(), request.id(), context.now()));
        var opened = new LinkedHashMap<String, Object>();
        opened.put("accountNumber", account.accountNumber());
        opened.put("openedOn", account.openedOn());
        opened.put("cifNumber", account.cifNumber());
        opened.put("productCode", account.productCode());
        opened.put("productVersion", account.productVersion());
        opened.put("branchCode", account.branchCode());
        opened.put(AKAD_CONFIRMED, true);
        context.audit("TABUNGAN_OPENED", TabunganContext.ACCOUNT_SUBJECT, account.accountNumber(), checker, null, opened, request.id());
    }

    private static ApprovalConflictException changed() {
        return new ApprovalConflictException("RECORD_CHANGED", "The customer or the product has changed since this was asked for");
    }
}
