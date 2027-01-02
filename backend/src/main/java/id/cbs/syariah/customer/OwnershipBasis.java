package id.cbs.syariah.customer;

/** Why a person is a beneficial owner (POJK 8/2023, Pasal 33; Perpres 13/2018). */
enum OwnershipBasis {
    OWNERSHIP,
    /** In control, or benefiting, without owning it. Needs a description. */
    CONTROL,
    /** A member of management, named only when nobody qualifies by the other two. */
    POSITION
}
