package id.cbs.syariah.customer;

import id.cbs.syariah.customer.CustomerExistsException.Reason;
import id.cbs.syariah.customer.CustomerRequests.Outcome;
import id.cbs.syariah.security.StaffUser;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Turns a registration or change of an entity that branch staff ask for into an Approval Request limited
 * to the entity's home branch. It is refused for the same reasons applying it would be.
 */
@Service
class EntityChangeRequests {

    private final JooqEntities entities;
    private final CustomerContext context;
    private final CustomerRequests requests;

    EntityChangeRequests(JooqEntities entities, CustomerContext context, CustomerRequests requests) {
        this.entities = entities;
        this.context = context;
        this.requests = requests;
    }

    /** Asks for a new CIF in the maker's own branch; returns the Approval Request's id. */
    long requestRegistration(EntitySubmission submission, StaffUser maker) {
        return requests.decide(() -> {
            context.requireInTheirTenant(maker);
            var data = submission.entity();
            requireValid(data);
            var refusal = findExisting(submission, null, true, maker);
            if (refusal != null) {
                return Outcome.refused(refusal);
            }
            // One Pending registration per NPWP; the mark keeps it from ever equalling a person's NIK.
            return requests.asked(CustomerKind.forEntityRegistration(data.riskLevel()), "NPWP-" + data.npwp(), maker.branchCode(), null,
                    EntityValues.asked(submission, maker.branchCode()), maker);
        });
    }

    /** Asks for a change of a CIF of the maker's own branch, even if they are also HQ; returns the Approval Request's id. */
    long requestChange(String cifNumber, EntitySubmission submission, StaffUser maker) {
        return requests.decide(() -> {
            context.requireInTheirTenant(maker);
            var found = entities.find(cifNumber).filter(e -> e.homeBranchCode().equals(maker.branchCode()));
            if (found.isEmpty()) {
                return requests.notFound(cifNumber, maker);
            }
            var current = found.get();
            var data = submission.entity();
            requireValid(data);
            var refusal = findExisting(submission, cifNumber, !data.sameIdentityAs(current.entity()), maker);
            if (refusal != null) {
                return Outcome.refused(refusal);
            }
            return requests.asked(CustomerKind.forEntityChange(current.entity().riskLevel(), data.riskLevel()), cifNumber,
                    current.homeBranchCode(), EntityValues.of(current.entity(), current.homeBranchCode()),
                    EntityValues.asked(submission, current.homeBranchCode()), maker);
        });
    }

    private void requireValid(EntityData data) {
        CustomerRequests.requireNone(EntityRules.violations(data, context.businessDate()), "entity.");
    }

    private CustomerExistsException findExisting(EntitySubmission submission, String cifNumber, boolean checkDuplicates,
            StaffUser maker) {
        var data = submission.entity();
        return requests.findExisting(Reason.NPWP_TAKEN, entities.findByNpwp(data.npwp(), cifNumber),
                checkDuplicates ? entities.findPossibleDuplicates(data, cifNumber) : List.of(),
                submission.differentFrom(), cifNumber, maker);
    }
}
