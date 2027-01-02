# Ledger structure: product subledgers, branch books joined by RAK, gapless journals

ADR 0003 makes the ledger real-time and append-only. This records the shape of what it posts.

**Product modules own the subledgers; the ledger owns the GL.** The balance of each tabungan, deposito and financing account lives in its product module's tables (`deposit`, `financing`), as ADR 0002 gives each module its own tables. The `ledger` module owns the chart of accounts, journal templates and journals. A module changes an account's balance and calls the ledger's posting API in the same transaction; each product's subledger total must equal its control account in the GL.

**Every journal line carries a branch, and each branch's books balance on their own.** GL balances are kept per account and branch. Each tenant has one RAK account; a branch's RAK position is its balance on that account, and the branch on the other side is read from the journal. When a journal touches two branches, such as a customer of branch 001 depositing cash at branch 002, the ledger adds RAK lines so that debits equal credits within each branch, not only across the bank. The bank-level trial balance is the sum of the branches, where RAK nets to zero. This is how BPRS accounting and OJK examination expect branches to work.

**Journals post on the current business date only.** A journal carries its tenant's current business date and the wall-clock time. A mistake on an earlier date is corrected by a reversal and a new posting on today's date, so a closed date's balances never change. Journals posted by EOD carry the date being closed. A journal names the staff member or System Actor who posted it and says which kind it is; posting with neither fails. While EOD runs, only its System Actor can post. A posting checks this after it has taken the journal counter, and EOD takes the same counter before it starts, so none slips past.

**One posting call, templated by role.** A module posts by naming a transaction type, an idempotency key of its own choosing, a reference to its business record, and amounts by role, each with a branch. The journal template for that transaction type and the account's product maps each role to a debit or credit on a GL account, so code names roles and never GL accounts. Posting again with the same idempotency key returns the journal already posted instead of posting twice, and says so: the caller must then roll back or skip its own subledger change, or it would apply that change twice against one journal. Only a repeat of the same posting (transaction type, product, reference, and amounts by role and branch) counts as a retry. Reusing a key for anything else is rejected, because returning the old journal would tell the caller that a movement was recorded when it was not. A rejection always rolls back the caller's transaction. Templates are versioned: a change takes effect from the next business date after maker-checker approval, each journal records the version it used, and old versions are kept.

**The caller gives each line its branch; the ledger adds RAK.** A customer-account line posts to the account's home branch, and a cash line to the branch where the cash moved. When a journal's lines fall in more than one branch, the ledger adds the matching RAK lines itself. Only the teller module's deliberate inter-branch cash movements post RAK directly.

**GL balances come from EOD snapshots.** There is no GL balance row updated on every posting, which would make busy accounts such as a branch's Kas Teller a lock every teller transaction waits on. EOD writes a balance per GL account, branch and business date; the current balance is the last snapshot plus the day's journal lines. Subledger balances, which withdrawals must check, are kept up to date with row locks in their modules. EOD compares each product's subledger total with its control account per branch, and a difference stops EOD: the business date does not advance until it is resolved. Each product module gives its totals through `SubledgerTotals`, and each tenant's `control_account` rows name the GL account. The snapshot of a closed date cannot be changed; the database refuses it.

**Journal numbers are gapless per tenant.** Each journal takes the next number from a counter row in the posting transaction, so a number is never skipped by a rolled-back posting and nobody has to explain a gap to an auditor. This serialises postings within one tenant for the moment the counter is held; at the expected load (ADR 0008) that costs little.

**Reversals are whole, approved, and final.** A reversal offsets the entire original journal on today's business date and links to it. It is an Approval Request (ADR 0011). A journal can be reversed once, and a reversal cannot itself be reversed: the correct entry is posted again instead. A partial correction is an ordinary new journal.

_Added by issue #20:_

- _A reversal copies the original's lines, RAK included, and swaps their sides. Today's template and RAK account play no part, because they may have changed. It keeps the original's transaction type, product, template version and reference, and the database refuses one that does not offset its original._
- _Each module that keeps records beside the journals undoes its own part through `SubledgerReversal`, in the same transaction, or refuses, and then nothing is reversed. The ledger asks all of them, since one journal can touch several. A module that recorded nothing for the journal does nothing: that is a mismatch, which a reversal corrects. A product with `SubledgerTotals` and no `SubledgerReversal` stops the application from starting._
- _ACCOUNTING and HQ ask for and check reversals in every branch. Whoever posted the journal may ask, but not check._
- _The original's idempotency key stays used. The correct entry takes a new one._

**The ledger never rounds.** Callers post `Money` amounts that are already rounded, each in a role from the journal template. When a calculation spread over many accounts leaves a remainder, such as a bagi hasil distribution, the caller posts it in the ROUNDING role, which the template maps to the rounding GL account. The ledger rejects a journal that does not balance rather than adjusting it.

## Considered Options

- **One generic account system in the ledger for every customer account.** It would centralise balances, but every product's rules would leak into the ledger, and the modules would no longer own their data.
- **One GL for the whole bank, with branch only as a reporting tag.** Simpler, but branch trial balances and RAK would have to be reconstructed later by re-splitting every journal.
- **Journal numbers from a database sequence.** Faster, but a rolled-back posting leaves a gap.
- **A GL balance row updated on every posting.** Always current, but it serialises every posting to a busy account.
