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
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What asking for a registration or change has in common for individuals and entities.
 *
 * <p>Naming an existing customer, perhaps of another branch, or a CIF that the maker cannot change is
 * audited, and that record is kept although the request is refused: it is committed before the refusal is
 * thrown, which is why the transactions are opened here and not by an annotation.
 */
@Component
class CustomerRequests {

    /** An Approval Request's id, or the refusal to throw once the transaction has committed. */
    record Outcome(long approvalRequestId, RuntimeException refusal) {

        static Outcome refused(RuntimeException refusal) {
            return new Outcome(0, refusal);
        }
    }

    private final CustomerContext context;
    private final Approvals approvals;
    private final TransactionTemplate transaction;

    CustomerRequests(CustomerContext context, Approvals approvals, TransactionTemplate transaction) {
        this.context = context;
        this.approvals = approvals;
        this.transaction = transaction;
    }

    long decide(Supplier<Outcome> request) {
        var outcome = transaction.execute(s -> request.get());
        if (outcome.refusal() != null) {
            throw outcome.refusal();
        }
        return outcome.approvalRequestId();
    }

    Outcome asked(CustomerKind kind, String subjectId, String homeBranchCode, Map<String, Object> before, Map<String, Object> after,
            StaffUser maker) {
        return new Outcome(approvals.request(new NewApprovalRequest(kind.name(), CustomerContext.SUBJECT_TYPE, subjectId, null,
                homeBranchCode, before, after), maker), null);
    }

    Outcome notFound(String cifNumber, StaffUser maker) {
        context.audit("CUSTOMER_CHANGE_NOT_FOUND", cifNumber, maker, null, null, null);
        return Outcome.refused(new CustomerNotFoundException());
    }

    /** @param prefix where the data is in the request body */
    static void requireNone(Map<String, String> violations, String prefix) {
        if (!violations.isEmpty()) {
            var fields = new LinkedHashMap<String, String>();
            violations.forEach((field, message) -> fields.put(prefix + field, message));
            throw new InvalidCustomerException(fields);
        }
    }

    /**
     * Why the submission must be refused, audited under the maker, or {@code null}. Possible duplicates
     * are accepted only when the maker named exactly those found now.
     *
     * @param sameNumber customers that have its identity number, which {@code taken} says
     */
    CustomerExistsException findExisting(Reason taken, List<CustomerMatch> sameNumber, List<CustomerMatch> possible,
            List<String> differentFrom, String cifNumber, StaffUser maker) {
        if (!sameNumber.isEmpty()) {
            return refused(taken, sameNumber, cifNumber, maker);
        }
        var named = Set.copyOf(differentFrom);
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
