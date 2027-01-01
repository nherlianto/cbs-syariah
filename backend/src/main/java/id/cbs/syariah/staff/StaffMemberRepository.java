package id.cbs.syariah.staff;

import java.time.Instant;
import java.util.Optional;

/** Persistence for the {@code staff_member} table. */
interface StaffMemberRepository {

    /** Inserts and returns the new id. */
    long insert(NewStaffMember member, StaffStatus status, Instant at);

    Optional<StaffMember> findById(long id);

    /** Like {@link #findById}, and locks the row until the transaction ends. */
    Optional<StaffMember> findByIdForUpdate(long id);

    boolean existsByUsername(String username);

    /** The id of the staff member whose email equals this one, ignoring case. */
    Optional<Long> findIdByEmailIgnoringCase(String email);

    void update(long id, String fullName, String email, String branchCode, Instant at);

    /** A page in id order, optionally only staff members with the given status. */
    StaffPage findPage(Optional<StaffStatus> status, int page, int size);

    /** Holds the current tenant's onboarding lock until the transaction ends. */
    void lockHqOnboarding();
}
