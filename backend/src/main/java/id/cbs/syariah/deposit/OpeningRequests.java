package id.cbs.syariah.deposit;

import id.cbs.syariah.approval.Approvals;
import id.cbs.syariah.approval.NewApprovalRequest;
import id.cbs.syariah.customer.Customers;
import id.cbs.syariah.security.StaffUser;
import java.util.OptionalLong;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Asks for an account. Apart from {@link AccountOpening}, because approvals need that one. */
@Service
class OpeningRequests {

    private final Customers customers;
    private final JooqProducts products;
    private final Approvals approvals;
    private final TabunganContext context;

    OpeningRequests(Customers customers, JooqProducts products, Approvals approvals, TabunganContext context) {
        this.customers = customers;
        this.products = products;
        this.approvals = approvals;
        this.context = context;
    }

    /**
     * Makes the Approval Request, limited to the customer's branch, and returns its id. Empty when the maker's own
     * branch has no such customer, even if they are also HQ; that attempt is audited, and the record stays.
     */
    @Transactional
    OptionalLong request(OpeningSubmission submission, StaffUser maker) {
        context.requireInTheirTenant(maker);
        if (!Boolean.TRUE.equals(submission.akadConfirmed())) {
            throw new InvalidTabunganException(AccountOpening.AKAD_CONFIRMED, "must be true");
        }
        var customer = customers.find(submission.cifNumber()).filter(c -> c.homeBranchCode().equals(maker.branchCode()));
        if (customer.isEmpty()) {
            context.audit("TABUNGAN_OPEN_NOT_FOUND", "CUSTOMER", submission.cifNumber(), maker, null, null, null);
            return OptionalLong.empty();
        }
        var found = customer.get();
        var product = products.inForce(submission.productCode())
                .orElseThrow(() -> new InvalidTabunganException("productCode", "is not a product"));
        // One Pending request per customer and product, since the subject names both.
        return OptionalLong.of(approvals.request(new NewApprovalRequest(TabunganKind.forOpening(found.riskLevel()).name(),
                TabunganContext.ACCOUNT_SUBJECT, found.cifNumber() + " " + product.code(), null, found.homeBranchCode(), null,
                AccountOpening.asked(found, product)), maker));
    }
}
