package id.cbs.syariah.staff;

/** A staff directory entry. */
record StaffMember(long id, String username, String fullName, String email, String branchCode, StaffStatus status) {}
