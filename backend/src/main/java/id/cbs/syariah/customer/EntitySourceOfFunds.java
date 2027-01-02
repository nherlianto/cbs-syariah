package id.cbs.syariah.customer;

/** Where an entity's money comes from. {@link #OTHER} needs a description. */
enum EntitySourceOfFunds {
    REVENUE,
    CAPITAL,
    CONTRIBUTIONS,
    DONATIONS,
    FINANCING,
    OTHER
}
