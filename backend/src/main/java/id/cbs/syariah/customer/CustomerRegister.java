package id.cbs.syariah.customer;

import id.cbs.syariah.approval.ApprovalConflictException;
import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.security.StaffUser;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The tenant's customers: applies approved registrations and changes, and serves searches and views, each
 * audited. Staff other than HQ reach only their own branch's customers.
 */
@Service
class CustomerRegister implements Customers {

    static final int MAX_PAGE_SIZE = 100;

    private final JooqCustomers customers;
    private final CustomerContext context;

    CustomerRegister(JooqCustomers customers, CustomerContext context) {
        this.customers = customers;
        this.context = context;
    }

    @Override
    @Transactional
    public Optional<CustomerSummary> find(String cifNumber) {
        context.requireTenant();
        return customers.find(cifNumber)
                .map(c -> new CustomerSummary(c.cifNumber(), c.customer().fullName(), c.homeBranchCode(), c.customer().riskLevel()));
    }

    /** Creates the CIF an approved request asks for, in the branch the request is limited to. */
    @Transactional(propagation = Propagation.MANDATORY)
    void register(ApprovalRequest request, StaffUser checker) {
        context.requireInTheirTenant(checker);
        customers.lockRegister();
        var data = CustomerValues.toData(request.after());
        requireStillValid(data);
        requireNoOtherCustomer(data, null, true, CustomerValues.differentFrom(request.after()));
        var customer = new Customer(customers.nextNumber(), request.branchCode(), data);
        refusingATakenNik(() -> customers.insert(customer, approved(request, checker)));
        context.audit("CUSTOMER_CREATED", customer.cifNumber(), checker, null, CustomerValues.of(data, customer.homeBranchCode()),
                request.id());
    }

    /** Applies an approved change, if the CIF is still what it was when the change was asked for. */
    @Transactional(propagation = Propagation.MANDATORY)
    void change(ApprovalRequest request, StaffUser checker) {
        context.requireInTheirTenant(checker);
        // Every change takes this lock, so the CIF cannot change between the comparison and the update.
        customers.lockRegister();
        var cifNumber = request.subjectId();
        var current = customers.find(cifNumber).orElseThrow(CustomerRegister::changed);
        var before = current.customer();
        if (!before.equals(CustomerValues.toData(request.before()))) {
            throw changed();
        }
        var data = CustomerValues.toData(request.after());
        requireStillValid(data);
        requireNoOtherCustomer(data, cifNumber, !data.sameIdentityAs(before), CustomerValues.differentFrom(request.after()));
        var approved = approved(request, checker);
        refusingATakenNik(() -> customers.update(cifNumber, data, approved));
        if (data.riskLevel() != before.riskLevel() || !data.riskReason().equals(before.riskReason())
                || data.pepStatus() != before.pepStatus()) {
            customers.addRiskLevel(cifNumber, data, approved);
        }
        context.audit("CUSTOMER_UPDATED", cifNumber, checker, CustomerValues.of(before, current.homeBranchCode()),
                CustomerValues.of(data, current.homeBranchCode()), request.id());
    }

    private JooqCustomers.Approved approved(ApprovalRequest request, StaffUser checker) {
        return new JooqCustomers.Approved(request.id(), request.maker(), checker.username(), context.businessDate(), context.now());
    }

    private static ApprovalConflictException changed() {
        return new ApprovalConflictException("RECORD_CHANGED", "The customer has changed since this was asked for");
    }

    private void requireStillValid(CustomerData data) {
        if (!CustomerRules.violations(data, context.businessDate()).isEmpty()) {
            throw new ApprovalConflictException("NO_LONGER_VALID", "The customer's data is no longer valid");
        }
    }

    private void requireNoOtherCustomer(CustomerData data, String cifNumber, boolean checkDuplicates, List<String> differentFrom) {
        if (!customers.findByNik(data.nik(), cifNumber).isEmpty()) {
            throw nikTaken();
        }
        if (checkDuplicates && customers.findPossibleDuplicates(data, cifNumber).stream()
                .anyMatch(match -> !differentFrom.contains(match.cifNumber()))) {
            throw new ApprovalConflictException("POSSIBLE_DUPLICATE",
                    "Another customer who may be the same person has appeared since this was asked for");
        }
    }

    /** The lock makes this impossible for changes that take it; the unique key covers any that would not. */
    private static void refusingATakenNik(Runnable write) {
        try {
            write.run();
        } catch (DuplicateKeyException e) {
            if (String.valueOf(e.getMessage()).contains("\"customer_nik_key\"")) {
                throw nikTaken();
            }
            throw e;
        }
    }

    private static ApprovalConflictException nikTaken() {
        return new ApprovalConflictException("NIK_TAKEN", "This NIK already belongs to a customer");
    }

    // Reads are not read-only transactions: their audit record is written in the same transaction.

    @Transactional
    CustomerPage search(CustomerSearch search, int page, int size, StaffUser actor) {
        context.requireInTheirTenant(actor);
        if (!search.hasCriterion()) {
            throw new InvalidCustomerException(Map.of("criteria", "give a CIF number, a NIK or a name"));
        }
        if (search.birthDate() != null && (search.birthDate().getYear() < 1 || search.birthDate().getYear() > 9999)) {
            throw new InvalidCustomerException(Map.of("birthDate", "must have a year between 1 and 9999"));
        }
        var result = customers.search(search, actor, page, size);
        var record = search.asAuditValues(page, size);
        record.put("shown", result.content().stream().map(CustomerPage.Row::cifNumber).toList());
        context.audit("CUSTOMER_SEARCHED", null, actor, null, record, null);
        return result;
    }

    /**
     * The customer, or empty when there is none that the staff member may see. Both are audited, so that
     * probing for other branches' customers leaves a trace.
     */
    @Transactional
    Optional<Customer> view(String cifNumber, StaffUser actor) {
        context.requireInTheirTenant(actor);
        var customer = customers.findVisibleTo(actor, cifNumber);
        context.audit(customer.isPresent() ? "CUSTOMER_VIEWED" : "CUSTOMER_VIEW_NOT_FOUND", cifNumber, actor, null, null, null);
        return customer;
    }
}
