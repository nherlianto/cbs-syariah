package id.cbs.syariah.customer;

import id.cbs.syariah.customer.CustomerExistsException.Reason;
import id.cbs.syariah.customer.CustomerRequests.Outcome;
import id.cbs.syariah.security.StaffUser;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Turns a registration or change of an individual that branch staff ask for into an Approval Request
 * limited to the customer's home branch. It is refused for the same reasons applying it would be.
 */
@Service
class CustomerChangeRequests {

    private final JooqCustomers customers;
    private final CustomerContext context;
    private final CustomerRequests requests;

    CustomerChangeRequests(JooqCustomers customers, CustomerContext context, CustomerRequests requests) {
        this.customers = customers;
        this.context = context;
        this.requests = requests;
    }

    /** Asks for a new CIF in the maker's own branch; returns the Approval Request's id. */
    long requestRegistration(CustomerSubmission submission, StaffUser maker) {
        return requests.decide(() -> {
            context.requireInTheirTenant(maker);
            var data = submission.customer();
            requireValid(data);
            var refusal = findExisting(submission, null, true, maker);
            if (refusal != null) {
                return Outcome.refused(refusal);
            }
            // The subject is the NIK: a new customer has no number yet, and this allows one Pending registration per person.
            return requests.asked(CustomerKind.forRegistration(data.riskLevel()), data.nik(), maker.branchCode(), null,
                    CustomerValues.asked(submission, maker.branchCode()), maker);
        });
    }

    /** Asks for a change of a CIF of the maker's own branch, even if they are also HQ; returns the Approval Request's id. */
    long requestChange(String cifNumber, CustomerSubmission submission, StaffUser maker) {
        return requests.decide(() -> {
            context.requireInTheirTenant(maker);
            var found = customers.find(cifNumber).filter(c -> c.homeBranchCode().equals(maker.branchCode()));
            if (found.isEmpty()) {
                return requests.notFound(cifNumber, maker);
            }
            var current = found.get();
            var data = submission.customer();
            requireValid(data);
            var refusal = findExisting(submission, cifNumber, !data.sameIdentityAs(current.customer()), maker);
            if (refusal != null) {
                return Outcome.refused(refusal);
            }
            return requests.asked(CustomerKind.forChange(current.customer().riskLevel(), data.riskLevel()), cifNumber,
                    current.homeBranchCode(), CustomerValues.of(current.customer(), current.homeBranchCode()),
                    CustomerValues.asked(submission, current.homeBranchCode()), maker);
        });
    }

    private void requireValid(CustomerData data) {
        CustomerRequests.requireNone(CustomerRules.violations(data, context.businessDate()), "customer.");
    }

    private CustomerExistsException findExisting(CustomerSubmission submission, String cifNumber, boolean checkDuplicates,
            StaffUser maker) {
        var data = submission.customer();
        return requests.findExisting(Reason.NIK_TAKEN, customers.findByNik(data.nik(), cifNumber),
                checkDuplicates ? customers.findPossibleDuplicates(data, cifNumber) : List.of(),
                submission.differentFrom(), cifNumber, maker);
    }
}
