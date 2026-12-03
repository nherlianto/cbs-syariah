package id.cbs.syariah.staff;

/** Another staff member already has this username or email. */
class DuplicateStaffMemberException extends RuntimeException {

    private final String field;

    DuplicateStaffMemberException(String field) {
        super("A staff member with this " + field + " already exists");
        this.field = field;
    }

    String field() {
        return field;
    }
}
