package id.cbs.syariah.customer;

import id.cbs.syariah.approval.ApprovalConflictException;
import id.cbs.syariah.approval.ApprovalRequest;
import id.cbs.syariah.security.StaffUser;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Applies approved registrations and changes of entities. {@link CustomerRegister} serves searches and views. */
@Service
class EntityRegister {

    private final JooqCustomers customers;
    private final JooqEntities entities;
    private final CustomerContext context;

    EntityRegister(JooqCustomers customers, JooqEntities entities, CustomerContext context) {
        this.customers = customers;
        this.entities = entities;
        this.context = context;
    }

    /** Creates the CIF an approved request asks for, in the branch the request is limited to. */
    @Transactional(propagation = Propagation.MANDATORY)
    void register(ApprovalRequest request, StaffUser checker) {
        context.requireInTheirTenant(checker);
        customers.lockRegister();
        var data = EntityValues.toData(request.after());
        requireStillValid(data);
        requireNoOtherEntity(data, null, true, CustomerValues.differentFrom(request.after()));
        var entity = new Entity(customers.nextNumber(), request.branchCode(), data);
        var approved = context.approved(request, checker);
        refusingATakenNpwp(() -> entities.insert(entity, approved));
        addRiskLevel(entity.cifNumber(), data, approved);
        context.audit("CUSTOMER_CREATED", entity.cifNumber(), checker, null, EntityValues.of(data, entity.homeBranchCode()), request.id());
    }

    /** Applies an approved change, if the CIF is still what it was when the change was asked for. */
    @Transactional(propagation = Propagation.MANDATORY)
    void change(ApprovalRequest request, StaffUser checker) {
        context.requireInTheirTenant(checker);
        // Every change takes this lock, so the CIF cannot change between the comparison and the update.
        customers.lockRegister();
        var cifNumber = request.subjectId();
        var current = entities.find(cifNumber).orElseThrow(CustomerRegister::changed);
        var before = current.entity();
        if (!before.equals(EntityValues.toData(request.before()))) {
            throw CustomerRegister.changed();
        }
        var data = EntityValues.toData(request.after());
        requireStillValid(data);
        requireNoOtherEntity(data, cifNumber, !data.sameIdentityAs(before), CustomerValues.differentFrom(request.after()));
        var approved = context.approved(request, checker);
        refusingATakenNpwp(() -> entities.update(cifNumber, data, approved));
        if (data.riskLevel() != before.riskLevel() || !data.riskReason().equals(before.riskReason())
                || data.strongestPepStatus() != before.strongestPepStatus()) {
            addRiskLevel(cifNumber, data, approved);
        }
        context.audit("CUSTOMER_UPDATED", cifNumber, checker, EntityValues.of(before, current.homeBranchCode()),
                EntityValues.of(data, current.homeBranchCode()), request.id());
    }

    private void addRiskLevel(String cifNumber, EntityData data, JooqCustomers.Approved approved) {
        customers.addRiskLevel(cifNumber, data.riskLevel(), data.riskReason(), data.strongestPepStatus(), approved);
    }

    private void requireStillValid(EntityData data) {
        if (!EntityRules.violations(data, context.businessDate()).isEmpty()) {
            throw new ApprovalConflictException("NO_LONGER_VALID", "The customer's data is no longer valid");
        }
    }

    private void requireNoOtherEntity(EntityData data, String cifNumber, boolean checkDuplicates, List<String> differentFrom) {
        if (!entities.findByNpwp(data.npwp(), cifNumber).isEmpty()) {
            throw npwpTaken();
        }
        if (checkDuplicates && entities.findPossibleDuplicates(data, cifNumber).stream()
                .anyMatch(match -> !differentFrom.contains(match.cifNumber()))) {
            throw new ApprovalConflictException("POSSIBLE_DUPLICATE",
                    "Another customer that may be the same entity has appeared since this was asked for");
        }
    }

    /** The lock makes this impossible for changes that take it; the unique key covers any that would not. */
    private static void refusingATakenNpwp(Runnable write) {
        try {
            write.run();
        } catch (DuplicateKeyException e) {
            if (String.valueOf(e.getMessage()).contains("\"customer_entity_npwp_key\"")) {
                throw npwpTaken();
            }
            throw e;
        }
    }

    private static ApprovalConflictException npwpTaken() {
        return new ApprovalConflictException("NPWP_TAKEN", "This NPWP already belongs to a customer");
    }
}
