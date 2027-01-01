package id.cbs.syariah.staff;

/** The directory entry is no longer what it was when the change was asked for, so nothing was changed. */
class StaffMemberChangedException extends RuntimeException {

    StaffMemberChangedException() {
        super("The staff member changed after this was requested");
    }
}
