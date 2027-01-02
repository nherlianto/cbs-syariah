package id.cbs.syariah.deposit;

/** No such customer or account, or none that the staff member may see; the two are answered the same way. */
class TabunganNotFoundException extends RuntimeException {

    TabunganNotFoundException() {
        super("There is no such customer or account");
    }
}
