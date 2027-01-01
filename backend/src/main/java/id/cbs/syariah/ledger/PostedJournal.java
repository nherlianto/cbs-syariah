package id.cbs.syariah.ledger;

/**
 * What {@link Ledger#post} did.
 *
 * @param number the journal's number in its tenant
 * @param alreadyPosted true when an earlier call with the same idempotency key had posted this journal
 *     and this call posted nothing: the caller must not apply its subledger change a second time
 */
public record PostedJournal(long number, boolean alreadyPosted) {}
