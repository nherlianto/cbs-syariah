package id.cbs.syariah.customer;

import java.util.List;

/** The person or entity is, or may be, a customer already. */
class CustomerExistsException extends RuntimeException {

    enum Reason {
        /** The NIK is another CIF's; nothing can override this. */
        NIK_TAKEN("This NIK already belongs to a customer"),
        /** The NPWP is another CIF's; nothing can override this. */
        NPWP_TAKEN("This NPWP already belongs to a customer"),
        /** The maker may send the change again, naming these CIF numbers as other customers. */
        POSSIBLE_DUPLICATE("These customers may be the same one");

        private final String message;

        Reason(String message) {
            this.message = message;
        }
    }

    private final Reason reason;
    private final transient List<CustomerMatch> matches;

    CustomerExistsException(Reason reason, List<CustomerMatch> matches) {
        super(reason.message);
        this.reason = reason;
        this.matches = List.copyOf(matches);
    }

    Reason reason() {
        return reason;
    }

    List<CustomerMatch> matches() {
        return matches;
    }
}
