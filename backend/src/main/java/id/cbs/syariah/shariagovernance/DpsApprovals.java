package id.cbs.syariah.shariagovernance;

import id.cbs.syariah.security.StaffUser;
import java.util.Optional;

/** The decisions of the current tenant's DPS. They are never changed or removed. */
public interface DpsApprovals {

    /**
     * Records and audits that the member approved this, in the caller's transaction, which must exist and also
     * activates what was approved.
     *
     * @return the approval's id, for the record that it lets take effect
     * @throws IllegalStateException when there is no tenant, or the staff member belongs to another one or does
     *     not hold the DPS role
     */
    long record(NewDpsApproval approval, StaffUser member);

    /**
     * The approval with this id, in the current tenant.
     *
     * @throws IllegalStateException when there is no current tenant, whatever the id
     */
    Optional<DpsApproval> find(long id);
}
