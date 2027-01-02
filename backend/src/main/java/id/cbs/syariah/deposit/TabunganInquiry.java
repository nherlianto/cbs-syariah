package id.cbs.syariah.deposit;

import id.cbs.syariah.customer.CustomerSummary;
import id.cbs.syariah.customer.Customers;
import id.cbs.syariah.security.StaffUser;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Shows accounts to staff. Everyone but HQ sees those of their own branch only. Each look is audited, also one that
 * finds nothing, so that probing for other branches' accounts leaves a trace.
 */
@Service
class TabunganInquiry {

    static final int MAX_PAGE_SIZE = 100;

    private final Customers customers;
    private final JooqAccounts accounts;
    private final JooqMovements movements;
    private final JooqProducts jooqProducts;
    private final Products products;
    private final TabunganContext context;

    TabunganInquiry(Customers customers, JooqAccounts accounts, JooqMovements movements, JooqProducts jooqProducts, Products products,
            TabunganContext context) {
        this.customers = customers;
        this.accounts = accounts;
        this.movements = movements;
        this.jooqProducts = jooqProducts;
        this.products = products;
        this.context = context;
    }

    // Not read-only transactions: the audit record is written in the same one.

    /** The customer's accounts, or empty when there is no such customer that the staff member may see. */
    @Transactional
    Optional<List<AccountSummary>> ofCustomer(String cifNumber, StaffUser actor) {
        context.requireInTheirTenant(actor);
        if (customers.find(cifNumber).filter(c -> actor.canAccessBranch(c.homeBranchCode())).isEmpty()) {
            context.audit("TABUNGAN_LIST_NOT_FOUND", "CUSTOMER", cifNumber, actor, null, null, null);
            return Optional.empty();
        }
        var found = accounts.ofCustomer(cifNumber).stream().map(a -> new AccountSummary(a.accountNumber(), a.productCode(),
                jooqProducts.version(a.productCode(), a.productVersion()).name(), a.branchCode(), a.openedOn(),
                a.balance().amount().toPlainString())).toList();
        context.audit("TABUNGAN_LISTED", "CUSTOMER", cifNumber, actor, null,
                Map.of("shown", found.stream().map(AccountSummary::accountNumber).toList()), null);
        return Optional.of(found);
    }

    /** The account with a page of its movements, or empty when there is none that the staff member may see. */
    // One snapshot, so that the balance and the newest movement always agree.
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    Optional<AccountView> view(String accountNumber, LocalDate from, LocalDate to, int page, int size, StaffUser actor) {
        context.requireInTheirTenant(actor);
        requireYear("from", from);
        requireYear("to", to);
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidTabunganException("from", "must not be after to");
        }
        var found = accounts.find(accountNumber).filter(a -> actor.canAccessBranch(a.branchCode()));
        var criteria = new LinkedHashMap<String, Object>();
        criteria.put("from", from);
        criteria.put("to", to);
        criteria.put("page", page);
        criteria.put("size", size);
        context.audit(found.isPresent() ? "TABUNGAN_VIEWED" : "TABUNGAN_VIEW_NOT_FOUND", TabunganContext.ACCOUNT_SUBJECT, accountNumber,
                actor, null, criteria, null);
        return found.map(a -> {
            var rows = movements.page(accountNumber, from, to, page, size).stream().map(AccountView.Row::of).toList();
            return new AccountView(a.accountNumber(), a.cifNumber(), customers.find(a.cifNumber()).map(CustomerSummary::fullName).orElseThrow(),
                    a.branchCode(), a.openedOn(), a.balance().amount().toPlainString(),
                    products.view(jooqProducts.version(a.productCode(), a.productVersion())),
                    new AccountView.Movements(rows, page, size, movements.count(accountNumber, from, to)));
        });
    }

    private static void requireYear(String field, LocalDate date) {
        if (date != null && (date.getYear() < 1 || date.getYear() > 9999)) {
            throw new InvalidTabunganException(field, "must have a year between 1 and 9999");
        }
    }
}
