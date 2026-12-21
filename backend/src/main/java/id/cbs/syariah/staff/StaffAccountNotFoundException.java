package id.cbs.syariah.staff;

/** No Keycloak user of the caller's tenant has this username; a user of another tenant counts as none. */
class StaffAccountNotFoundException extends RuntimeException {

    StaffAccountNotFoundException() {
        super("No Keycloak user of this tenant has that username");
    }
}
