package id.cbs.syariah.staff;

class StaffMemberNotFoundException extends RuntimeException {

    StaffMemberNotFoundException(long id) {
        super("No staff member with id " + id);
    }
}
