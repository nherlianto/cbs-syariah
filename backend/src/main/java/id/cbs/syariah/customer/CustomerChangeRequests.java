package id.cbs.syariah.customer;

import id.cbs.syariah.approval.Approvals;
import id.cbs.syariah.approval.NewApprovalRequest;
import id.cbs.syariah.customer.CustomerExistsException.Reason;
import id.cbs.syariah.security.StaffUser;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Turns a registration or change that branch staff ask for into an Approval Request limited to the
 * customer's home branch. It is refused for the same reasons applying it would be.
 *
 * <p>Naming an existing customer, perhaps of another branch, or a CIF that the maker cannot change is
 * audited, and that record is kept although the request is refused: it is committed before the refusal is thrown, which is why the transactions are
 * opened here and not by an annotation.
 */
@Service
class CustomerChangeRequests {

    /** An Approval Request's id, or the refusal to throw once the transaction has committed. */
    private record Outcome(long approvalRequestId, RuntimeException refusal) {}

    private final JooqCustomers customers;
    private final CustomerContext context;
    private final Approvals approvals;
    private final TransactionTemplate transaction;

    CustomerChangeRequests(JooqCustomers customers, CustomerContext context, Approvals approvals, TransactionTemplate transaction) {
        this.customers = customers;
        this.context = context;
        this.approvals = approvals;
        this.transaction = transaction;
    }

    /** Asks for a new CIF in the maker's own branch; returns the Approval Request's id. */
    long requestRegistration(CustomerSubmission submission, StaffUser maker) {
        return decide(() -> {
            context.requireInTheirTenant(maker);
            var data = submission.customer();
            requireValid(data);
            var refusal = findExisting(submission, null, true, maker);
            if (refusal != null) {
                return new Outcome(0, refusal);
            }
            // The subject is the NIK: a new customer has no number yet, and this allows one Pending registration per person.
            return asked(CustomerKind.forRegistration(data), data.nik(), maker.branchCode(), null,
                    CustomerValues.asked(submission, maker.branchCode()), maker);
        });
    }

    /** Asks for a change of a CIF of the maker's own branch, even if they are also HQ; returns the Approval Request's id. */
    long requestChange(String cifNumber, CustomerSubmission submission, StaffUser maker) {
        return decide(() -> {
            context.requireInTheirTenant(maker);
            var found = customers.find(cifNumber).filter(c -> c.homeBranchCode().equals(maker.branchCode()));
            if (found.isEmpty()) {
                context.audit("CUSTOMER_CHANGE_NOT_FOUND", cifNumber, maker, null, null, null);
                return new Outcome(0, new CustomerNotFoundException());
            }
            var current = found.get();
            var data = submission.customer();
            requireValid(data);
            var refusal = findExisting(submission, cifNumber, !data.sameIdentityAs(current.customer()), maker);
            if (refusal != null) {
                return new Outcome(0, refusal);
            }
            return asked(CustomerKind.forChange(current.customer(), data), cifNumber, current.homeBranchCode(),
                    CustomerValues.of(current.customer(), current.homeBranchCode()),
                    CustomerValues.asked(submission, current.homeBranchCode()), maker);
        });
    }

    private long decide(Supplier<Outcome> request) {
        var outcome = transaction.execute(s -> request.get());
        if (outcome.refusal() != null) {
            throw outcome.refusal();
        }
        return outcome.approvalRequestId();
    }

    private Outcome asked(CustomerKind kind, String subjectId, String homeBranchCode, Map<String, Object> before,
            Map<String, Object> after, StaffUser maker) {
        return new Outcome(approvals.request(new NewApprovalRequest(kind.name(), CustomerContext.SUBJECT_TYPE, subjectId, null,
                homeBranchCode, before, after), maker), null);
    }

    private void requireValid(CustomerData data) {
        var violations = CustomerRules.violations(data, context.businessDate());
        if (!violations.isEmpty()) {
            var fields = new LinkedHashMap<String, String>();
            violations.forEach((field, message) -> fields.put("customer." + field, message));
            throw new InvalidCustomerException(fields);
        }
    }

    /**
     * Why the submission must be refused, audited under the maker, or {@code null}. Possible duplicates
     * are accepted only when the maker named exactly those found now.
     */
    private CustomerExistsException findExisting(CustomerSubmission submission, String cifNumber, boolean checkDuplicates,
            StaffUser maker) {
        var data = submission.customer();
        var sameNik = customers.findByNik(data.nik(), cifNumber);
        if (!sameNik.isEmpty()) {
            return refused(Reason.NIK_TAKEN, sameNik, cifNumber, maker);
        }
        var possible = checkDuplicates ? customers.findPossibleDuplicates(data, cifNumber) : List.<CustomerMatch>of();
        var named = Set.copyOf(submission.differentFrom());
        if (possible.isEmpty() && !named.isEmpty()) {
            throw new InvalidCustomerException(Map.of("differentFrom", "there are no possible duplicates to name"));
        }
        if (!named.equals(Set.copyOf(possible.stream().map(CustomerMatch::cifNumber).toList()))) {
            return refused(Reason.POSSIBLE_DUPLICATE, possible, cifNumber, maker);
        }
        return null;
    }

    private CustomerExistsException refused(Reason reason, List<CustomerMatch> matches, String cifNumber, StaffUser maker) {
        var shown = matches.stream()
                .map(m -> Map.of("cifNumber", m.cifNumber(), CustomerValues.HOME_BRANCH_CODE, m.homeBranchCode()))
                .toList();
        context.audit("CUSTOMER_DUPLICATE_FOUND", cifNumber, maker, null, Map.of("reason", reason.name(), "shown", shown), null);
        return new CustomerExistsException(reason, matches);
    }
}
