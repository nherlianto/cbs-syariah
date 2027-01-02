package id.cbs.syariah.deposit;

import id.cbs.syariah.approval.Approvals;
import id.cbs.syariah.approval.NewApprovalRequest;
import id.cbs.syariah.security.StaffUser;
import java.time.DateTimeException;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Asks the DPS for a product or a new version of one. Apart from {@link Products}, because approvals need that one. */
@Service
class ProductRequests {

    private final Products products;
    private final Approvals approvals;
    private final TabunganContext context;

    ProductRequests(Products products, Approvals approvals, TabunganContext context) {
        this.products = products;
        this.approvals = approvals;
        this.context = context;
    }

    /** Makes the Approval Request and returns its id. A product belongs to the whole tenant, so it names no branch. */
    @Transactional
    long request(ProductSubmission submission, StaffUser maker) {
        context.requireInTheirTenant(maker);
        var opinionDate = date(submission.opinionDate());
        if (opinionDate.isAfter(context.businessDate())) {
            throw new InvalidTabunganException("opinionDate", "must not be after the business date");
        }
        var current = products.current(submission.code());
        return approvals.request(new NewApprovalRequest(TabunganKind.TABUNGAN_PRODUCT.name(), TabunganContext.PRODUCT_SUBJECT,
                submission.code(), null, current, Products.asked(submission, current, opinionDate)), maker);
    }

    private static LocalDate date(String text) {
        try {
            var date = LocalDate.parse(text);
            if (date.getYear() >= 1 && date.getYear() <= 9999) {
                return date;
            }
        } catch (DateTimeException e) {
            // Reported below.
        }
        throw new InvalidTabunganException("opinionDate", "must be a date");
    }
}
