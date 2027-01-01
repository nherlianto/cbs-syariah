package id.cbs.syariah.staff;

/** A staff directory entry. */
record StaffMember(long id, String username, String fullName, String email, String branchCode, StaffStatus status) {

    /** This entry with the changes made; the username and status stay. */
    StaffMember with(StaffMemberChanges changes) {
        return new StaffMember(id, username, changes.fullName(), changes.email(), changes.branchCode(), status);
    }
}
