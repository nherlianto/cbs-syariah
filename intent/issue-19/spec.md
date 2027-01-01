# Spec: Ledger core: chart of accounts, journal templates and posting

From: intent.md (issue #19).

Terms used below, beyond `GLOSSARY.md`:

- **Posting**: one call to the ledger by a product module, which results in one journal.
- **Role**: the name a posting gives an amount, such as `CASH` or `CUSTOMER_ACCOUNT`. The journal template maps it to a side and a GL account.

An earlier build of this issue, PR #23, was closed without merging. Its design informed this spec. The plan may reuse its code where the code meets the requirements below.

## Requirements

**Configuration**

- **R1.** Each tenant has its own chart of accounts and its own journal templates. A template belongs to one transaction type and product, and is versioned. Each version has an effective business date and one line per role: debit or credit, and a GL account of the same tenant. (Criterion 1)
- **R2.** The application can read the chart of accounts and the templates but not change them. (Criterion 1, and the boundary that leaves maintenance to #22)
- **R3.** A synthetic chart of accounts and synthetic templates, marked "synthetic, not for production", are loaded only by the tests and the dev seed. They hold the accounts and the four templates that criterion 2 lists. Starting without the dev profile loads none of them. (Criterion 2)

**Posting**

- **R4.** A module posts by naming a transaction type, a product, an idempotency key, a reference, and one or more amounts, each with a role and a branch. It gets back the journal number, and whether this call posted it (R7). It cannot name a GL account, a side, a date or a tenant. (Criterion 3)
- **R5.** The template version used is the one with the latest effective date on or before the tenant's current business date. (Criterion 3)
- **R6.** Posting happens in the caller's transaction. Without one, the call fails. If the ledger rejects a posting, the caller's transaction cannot commit, even when the caller catches the exception. (Goal)
- **R7.** Posting again with the same idempotency key in the same tenant returns the existing journal's number and posts nothing. The result says that the journal was already there, because the caller must then not apply its subledger change a second time. This holds when the two calls run at the same time, and when the second comes on a later business date. Reusing a key for a *different* posting is rejected (C1). (Criterion 4)
- **R8.** A journal records the tenant's current business date, the wall-clock time, the template version, the reference and the acting staff member. Without a staff member, posting throws `IllegalStateException` (C2). (Criterion 5)
- **R9.** A journal and its lines cannot be changed or deleted. The application's database role has no `UPDATE` or `DELETE` grant on them, and the database also refuses both for the tables' owner. (Criterion 5)
- **R10.** A posting whose debits and credits differ is rejected and leaves nothing behind: no journal, no lines, no used number. The ledger checks this before it writes. The database checks it again and refuses an unbalanced journal, overall or within a branch, and a journal whose lines are missing or added later. (Criteria 6, 7)
- **R11.** A posting is rejected when no template is in force, a role is not in the template, a branch does not exist in the tenant, an amount is zero or negative, or RAK is needed and the tenant has no RAK account. (Criteria 3, 7)
- **R12.** When a journal's lines leave a branch unbalanced, the ledger adds one RAK line in each such branch, so that every branch's debits equal its credits. It adds none when every branch already balances. Lines it adds are marked as its own. (Criterion 7)
- **R13.** Journal numbers start at 1 in each tenant and have no gaps or repeats, including when postings run at the same time or roll back. (Criterion 8)
- **R14.** The ledger never rounds. An amount is a `Money`, which cannot hold more than two decimals. (ADR 0013)

**Inquiry**

- **R15.** `GET /api/journals` lists journals newest first, filtered by any of business date range, reference and GL account, and paged. `GET /api/journals/{number}` returns one. No endpoint posts, changes or deletes a journal. (Criterion 9)
- **R16.** HQ and ACCOUNTING see every line of their tenant's journals. Other staff see only lines of their own branch. A journal with no line in their branch is absent from their list and gives 404, the same answer as a number that does not exist. A GL account filter matches only lines the caller may see. ACCOUNTING's access is decided in C3. (Criterion 9)
- **R17.** Every inquiry is audited as a view, including one that ends in 404. (Criterion 9)

**Isolation**

- **R18.** Tenant B cannot read tenant A's accounts, templates or journals, post with A's templates, or write into A's journals. The same idempotency key and the same journal number can exist in both tenants independently. (Criterion 11)
- **R19.** With no tenant in the transaction, posting and inquiry throw `IllegalStateException`. (Follows #16)

**Tests**

- **R20.** Each requirement has a test that fails without it. jqwik property tests against the real database, connected as the application role, cover: accepted journals balance overall and in each branch; unbalanced ones are rejected and leave no trace; numbers stay gapless across concurrent and rolled-back postings. (Criterion 10)

## Design

### `ledger` module: public API

`Ledger.post(posting)` returns the journal number and whether the journal was already posted. Around it are value types for the posting, its amounts and the transaction type. Product and role are codes, so a new product or transaction type needs configuration, not a change to the ledger.

| Case | Exception |
|---|---|
| Debits and credits differ | `UnbalancedJournalException` |
| Any other rejection in R11, or the key conflict in C1 | `PostingRejectedException` |
| No active transaction | `IllegalTransactionStateException` |
| No tenant | `IllegalStateException`, from `CurrentTenant.require()` |
| No staff member (C2) | `IllegalStateException` |

None of these is mapped to an HTTP status here, because the ledger has no posting endpoint. The product module that calls it decides what its user sees.

### Order of a posting

1. Check the tenant, then the staff member.
2. Look up the idempotency key. If it is there, return that journal (R7, C1).
3. Read the business date, the template in force and the branches, then build the lines and the RAK lines. Every rejection in R10 and R11 happens here, before anything is locked.
4. Lock the tenant's counter row.
5. Look up the key again, because a concurrent call with the same key may have committed while this one waited.
6. Advance the counter, then insert the journal and all its lines.

The counter stays locked until the caller's transaction ends, so a product module should post last. If the result says the journal was already posted, the module rolls back or skips its own change. ADR 0013 accepts that postings within one tenant wait for each other. Step 5 needs the default `READ COMMITTED` isolation.

### Tables

One migration, the next free version (V9 today). Every table has `tenant_id` first in its keys and forced row-level security.

| Table | Key | Holds | Application role may |
|---|---|---|---|
| `gl_account` | code | name; whether it is the tenant's RAK account (at most one, see C4) | read |
| `journal_template` | transaction type, product, version | effective date, unique within the transaction type and product | read |
| `journal_template_line` | the template's key, role | side, GL account | read |
| `journal_counter` | tenant only | last number used | read, insert, update |
| `journal` | number | business date, time posted, transaction type, product, template version, idempotency key (unique per tenant), reference, staff member, number of lines | read, insert |
| `journal_line` | journal number, line number | role, GL account, branch, side, amount `NUMERIC(19,2)` above 0, whether the ledger added it | read, insert |

- V4 grants `UPDATE` and `DELETE` on new tables by default, so the migration must revoke them.
- The balance check is a database trigger. The number of lines stored on the journal is what lets the database notice a missing or extra line.
- The branch on a line is checked through the `branch` module's API, not a foreign key, because each module owns its tables (ADR 0002).

### Endpoints

| Request | Result |
|---|---|
| `GET /api/journals?from&to&reference&glAccount&page&size` | A page of journals with their visible lines. Dates are business dates, inclusive. The reference matches exactly. `size` is 20 by default and 100 at most. |
| `GET /api/journals/{number}` | One journal with its visible lines, or 404 |

A bad filter gives a 400 problem detail. Amounts are returned as text, so that no JSON reader loses a digit. The idempotency key is not returned.

### Events

Each inquiry publishes an `AuditableAction` in the transaction of the read: `JOURNAL_LISTED` with the filters used, `JOURNAL_VIEWED`, or `JOURNAL_VIEW_NOT_FOUND`. The ledger publishes none for a posting. The module that calls it audits the business action, such as the cash deposit, in the same transaction, and the journal itself records who posted it.

### Decision records

The build stage amends **ADR 0013** with the decisions on C1, C2 and C4, and the branch visibility rule in **`CLAUDE.md`** with the exception in C3.

## How each constraint is met

| Constraint | Met by |
|---|---|
| Every row has a tenant | The tables above; R18 |
| Every transaction is tenant-scoped | R4: a posting cannot name a tenant. R19 |
| Configuration is per tenant | R1 |
| Isolation is tested | R18, R20 |
| Atomic posting | R6 |
| Append-only | R9. Reversals come with #20 |
| Balanced | R10, R12 |
| Templated | R4, R5 |
| Money | R14, and `NUMERIC(19,2)` columns. The synthetic COA has a rounding account; no template uses it yet |
| Business date | R5 and R8 read it from `BusinessDates` |
| Ta'zir goes to dana kebajikan | The synthetic COA has the account. The posting itself comes with murabahah |
| Murabahah, mudharabah and wadiah are never modelled as interest | Account and template names use the glossary's terms |
| Every action is audited | R17 for views. Postings are audited by the calling module |
| Staff see only their own branch | R16, with the exception in C3 |
| Platform operator never sees customer data | `/api/journals` is outside `/api/platform/**`, so their token is refused |
| Sensitive actions need maker-checker | None here: templates cannot be changed (R2), and reversals are #20 |
| Customer data stays in Indonesia | Not affected. Exception messages may name codes and journal numbers, never amounts or references |
| Golden tests | No calculation here beyond adding debits and credits, so no signed-off figure is needed |

## Out of scope

- Reversals (#20), template maintenance (#22), EOD snapshots and GL balances (#21), and product subledgers.
- Refusing postings while the tenant's EOD runs. #21 covers it.
- A reference chart of accounts for real tenants, and copying it at onboarding. An accountant has to supply it. The synthetic one must not be used as a starting point.
- Accounts beyond criterion 2, such as deferred margin. They come with the product that needs them.
- Database enforcement of gapless numbers. The database refuses a repeated number, but only the ledger module's code guarantees there is no gap.

## Dependencies

#16 (PR #28) must be merged before the build starts, because R19 uses its `CurrentTenant`. #6 and ADR 0013, which the intent names, are on `main`.

## Areas of concern

C1. **Reusing an idempotency key for a different posting.** Criterion 4 says a repeated key returns the existing journal and posts nothing. It does not say what happens when the amounts, branches, reference or transaction type differ. Returning the old journal would tell the caller that its money movement was recorded when it was not.
- Option A (recommended): a repeat counts as a retry only if the whole posting is the same. Anything else is rejected, and the caller's transaction rolls back.
- Option B: follow the criterion literally and always return the existing journal. A bug in a product module could then change a subledger with no matching journal, which only the EOD control-account check would catch.

Owner: accounting
Decision: Option A (2027-01-01).

C2. **Who a journal names when no staff member is acting.** Criterion 5 asks for the acting staff member. ADR 0013 also has EOD post journals, and EOD has no staff member. The audit log has the same gap, recorded on #21.
- Option A (recommended): for now, posting requires a staff member and throws `IllegalStateException` without one. #21 adds a system actor to journals and the audit log together, once compliance has approved how it is recorded. That only adds to the table, so nothing posted before it changes.
- Option B: define the system actor for journals now. Nothing would use it until EOD exists, and it could end up different from the audit log's.

Owner: compliance
Decision: Option A (2027-01-01).

C3. **ACCOUNTING sees every branch's journals.** Criterion 9 gives ACCOUNTING the whole tenant. `CLAUDE.md` says staff see only their own branch unless they hold an HQ role.
- Option A (recommended): allow it, for journal inquiry only, and record the exception in `CLAUDE.md`. Accountants reconcile RAK and control accounts across branches, which one branch's lines cannot show.
- Option B: keep the rule as written. An accountant who needs the whole tenant is also given the HQ role, which brings HQ's other powers, such as managing staff.

Owner: compliance
Decision: Option A (2027-01-01).

C4. **One RAK account per tenant.** Criterion 2 lists a single RAK account, and ADR 0013 says RAK nets to zero across the tenant. With one account, a RAK line shows its own branch but not the branch on the other side; that has to be read from the rest of the journal. Journals are append-only, so lines posted this way keep this form.
- Option A (recommended): one RAK account, with balances kept per branch. It matches the criterion and the ADR, and a branch's RAK position is its balance on that account.
- Option B: also record the other branch on each RAK line. This gives balances between each pair of branches, but a journal across three or more branches needs a rule for pairing them.
- Option C: separate asset and liability RAK accounts, if the tenant's PAPSI or OJK reporting needs them in the GL rather than only in the report.

Owner: accounting
Decision: Option A (2027-01-01).
