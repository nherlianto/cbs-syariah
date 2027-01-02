package id.cbs.syariah.customer;

/** Whether the customer is a politically exposed person (POJK 8/2023, Pasal 36), or close to one (Pasal 39). */
enum PepStatus {
    NONE,
    PEP,
    FAMILY_OR_ASSOCIATE
}
