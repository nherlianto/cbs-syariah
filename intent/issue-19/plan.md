# Plan: Ledger core: chart of accounts, journal templates and posting

From: intent.md and spec.md (issue #19). C1 to C4 are all decided as option A.

Main paths are under `backend/src/main/java/id/cbs/syariah/`, test paths under `backend/src/test/java/id/cbs/syariah/`. There is no new dependency and no frontend change.

## Starting point

The closed PR #23 built most of this. Its last commit is `423bd51`, on branch `agent/issue-19`. Take files from it one step at a time with `git show 423bd51:<path>`; don't merge the branch, which is behind `main`. Everything taken is reviewed again as new code.

These parts of it must change:

| In PR #23 | Here |
|---|---|
| The migration is `V7__ledger.sql` | V7 and V8 are taken. Use the next free number, V9 today |
| `post` returns a `long` | It returns `PostedJournal(number, alreadyPosted)` (R4, R7) |
| `PostingAmount` refuses a zero or negative amount in its constructor, with `IllegalArgumentException` | `post` refuses it, with `PostingRejectedException`. In the constructor, a caller could catch the exception and still commit its own change (R6, R11) |
| A missing tenant is noticed only indirectly | `CurrentTenant.require()` comes first, in posting and in inquiry (R19) |

## Files that change

### `ledger` module

All in the package `ledger`. Only the first table is public.

| Public type | What it is |
|---|---|
| `Ledger` | Interface with `PostedJournal post(Posting posting)`. Its Javadoc states the contract below |
| `PostedJournal` | Record: `long number`, `boolean alreadyPosted` |
| `Posting` | Record: transaction type, product, idempotency key, reference, amounts in order |
| `PostingAmount` | Record: role, branch code, `Money` |
| `TransactionType` | Record around a code, with constants for the two tabungan types |
| `PostingRejectedException`, `UnbalancedJournalException` | Unchecked. Messages name codes and journal numbers, never amounts or references |

The constructors refuse only malformed values, with `IllegalArgumentException`: a code that is not upper-case letters, digits and underscores (40 at most), a blank key or reference or one over 100 characters, no amounts. A missing part is a `NullPointerException`.

The Javadoc of `post` tells the caller to post last, because the tenant's counter stays locked until the transaction ends; to roll back or skip its own change when `alreadyPosted` is true; to use `READ COMMITTED`; and to audit its own business action.

| Internal type | What it does |
|---|---|
| `PostingService` | Implements `Ledger` |
| `JournalLines` | Pure: turns a template, the RAK account and the amounts into lines, and adds the RAK lines |
| `JournalTemplate`, `TemplateLine`, `JournalLine`, `Side`, `Codes` | Values used by the two above |
| `JooqJournalTemplates` | Reads the version in force, and the tenant's RAK account |
| `JooqJournals` | Finds a journal by key, locks the counter, inserts |
| `JournalController`, `JournalInquiry`, `JooqJournalQueries` | The two `GET` endpoints, their rules and audit events, their queries |
| `JournalQuery`, `JournalPage`, `JournalView` | Filters and responses. `JournalView` gives amounts as text and has no idempotency key |
| `JournalErrorHandler`, `InvalidJournalQueryException`, `JournalNotFoundException` | 400 and 404 problem details |
| `package-info.java` | Describes the public API |

**`PostingService.post`** is `@Transactional(propagation = MANDATORY)`, so it fails without a transaction, and any exception it throws marks the caller's transaction rollback-only. In order:

1. `CurrentTenant.require()`, then `CurrentStaff.get()`.
2. Find the key. If it exists, compare and return, or reject (C1).
3. Refuse amounts that are not positive.
4. Read `BusinessDates.today()` and the template in force, check each branch with `Branches.exists()`, and build the lines.
5. Lock the counter row, creating it at 0 if the tenant has none.
6. Find the key again, as in step 2.
7. Advance the counter, insert the journal, then all its lines in one statement.

A repeat is a retry when the transaction type, product and reference are equal, and the caller's amounts match by role, branch and amount, in order. The comparison leaves out the lines marked as added by the ledger. It must not go by the role `RAK`, because the teller module may post that role itself. The business date, template version and staff member are not compared: a retry may come the next day, or from someone else.

**`JournalLines`** first takes each amount's side and GL account from the template, then checks that debits equal credits, then adds one RAK line per unbalanced branch, in branch code order: a credit where the branch has more debits, a debit where it has more credits.

**`JournalInquiry`** calls `CurrentTenant.require()` before it validates filters. Its transactions are not read-only, because the audit record is written in them. The controller throws the 404 after the transaction has committed, so the audit record stays. A 400 reads nothing and is not audited, as in the audit log's own endpoint. The ACCOUNTING exception (C3) lives here, not in `StaffUser.canAccessBranch`, which other modules use.

### Database

`backend/src/main/resources/db/migration/V<next>__ledger.sql` creates the six tables in the spec. Beyond what the spec says:

- `gl_account.purpose` is null or `RAK`, and unique per tenant, which gives at most one RAK account (C4).
- `journal.line_count` is at least 2. `journal_line.added_by_ledger` marks the ledger's own lines.
- Foreign keys, all starting with `tenant_id`: template line to template and GL account, journal to template version, journal line to journal and GL account.
- Indexes for the inquiry: journals by business date and by reference; lines by GL account and by branch.
- Grants: revoke every write on the three configuration tables, every `UPDATE`, `DELETE` and `TRUNCATE` on `journal` and `journal_line`, and `DELETE` and `TRUNCATE` on `journal_counter`.
- Triggers:
  1. Before `UPDATE` or `DELETE` on `journal` and `journal_line`: refuse, for every role.
  2. After each `INSERT` statement on `journal_line`: every journal touched has exactly `line_count` lines and balances overall and in each branch.
  3. At commit, for each new `journal`: it has its lines.

`backend/src/main/resources/db/dev/R__dev_seed_ledger.sql` holds the synthetic chart of accounts and templates, headed "SYNTHETIC, NOT FOR PRODUCTION". It loads them for the tenants in the Flyway placeholder `synthetic_ledger_tenants`, which `application-dev.yml` sets to `bprsa,bprsb`. Keep the settings already in that file. Tests run this same file for their own tenants, so the two cannot drift apart.

### Documents

- `docs/adr/0013-ledger-structure.md`: a key reused for a different posting is rejected (C1); the result says when a journal was already posted, and what the caller must then do; a journal needs a staff member until #21 adds a system actor (C2); each tenant has one RAK account (C4).
- `CLAUDE.md`, the branch rule under "Compliance constraints": ACCOUNTING may also see every branch's journals (C3).

### Tests

| File | Change |
|---|---|
| `ledger/LedgerTestData.java` (new) | Sets up and clears a tenant with three branches, a business date and the synthetic ledger |
| `ledger/PostingTests.java`, `ledger/JournalLinesTests.java` (new) | Unit tests of the value types and the line builder |
| `ledger/JournalLinesProperties.java`, `ledger/Balanced.java` (new) | jqwik properties of the line builder, and the generator of balanced amounts |
| `ledger/LedgerPostingIntegrationTests.java` (new) | Posting, the database's own checks, and isolation, as the application role |
| `ledger/LedgerPostingProperties.java` (new) | jqwik properties against the real database |
| `ledger/JournalApiIntegrationTests.java` (new) | The endpoints, branch visibility and audit records |
| `TenancyTests.java` | The six tables join `TENANT_TABLES`, with seeded rows. The expected counts grow to match. Clean-up truncates the append-only tables |
| `ApplicationStartupTests.java` | The six tables join the list of tables that migrations leave empty |
| `DevSeedTests.java` | The synthetic accounts and templates are loaded for both dev tenants |

No other existing test changes, and no existing assertion is weakened.

## Order of work

Write each step's tests first and see them fail. Each step is one commit and ends with the ledger, tenancy and module tests passing. `./gradlew build` runs once, after the last step. Steps 2 and 3 share a commit, and the direct SQL checks of step 2 are committed with step 4, because they live in the same test class.

1. **Value types and `JournalLines`** (R4, R10, R12, R14), with their unit and property tests. No database.
2. **The migration** (R1, R2, R9, R10, R18), with `TenancyTests`, `ApplicationStartupTests` and the database's own checks, written as direct SQL under the application role and the owner.
3. **The synthetic seed** (R3), with `DevSeedTests` and `LedgerTestData`.
4. **Posting** (R4 to R8, R10 to R13, R19), with `LedgerPostingIntegrationTests` and `LedgerPostingProperties`.
5. **Inquiry** (R15 to R17, R19), with `JournalApiIntegrationTests`.
6. **ADR 0013 and `CLAUDE.md`.**

Then run spec-reviewer, security-reviewer and test-reviewer on the whole change. security-reviewer must PASS.

## Risks

- **The migration is the riskiest step.** Once real journals exist, the tables can only be extended. The choices that are hard to reverse are one RAK account (C4), numbers that never restart, and the lines' branch and side columns. Until a tenant goes live, a dev database can be reset.
- **A caller that ignores `alreadyPosted`** applies its subledger change twice against one journal. The ledger cannot detect this. The Javadoc and ADR 0013 state the rule, and each product module's tests must cover a retry. The alternative, throwing on a retry, contradicts criterion 4.
- **The counter serialises a tenant's postings.** A module that does slow work after posting makes every other posting of that tenant wait. Accepted in ADR 0013.
- **A transaction above `READ COMMITTED`** would not see a concurrent retry that had just committed. The unique key still prevents a second journal, but the caller gets a database error instead of the existing number.
- **Gaps are prevented only by the ledger's code**, as the spec says under "Out of scope".
- **The synthetic accounts could be mistaken for a reference chart.** The file's heading, its place in `db/dev` and the startup test guard against it.
- **Postings are not refused while EOD runs** until #21. No product module posts yet. A posting reads the business date before it waits for the counter, so a check of `eod_running` alone would leave a gap: #21 must also take the tenant's counter lock before it moves the date, or have `post` read the date again once it holds the lock.

## Proof

| Requirement | Test that proves it |
|---|---|
| R1 | `LedgerPostingIntegrationTests`: every ledger foreign key includes the tenant; the template version in force is used and recorded. `TenancyTests`: row-level security and keys of the six tables |
| R2 | `LedgerPostingIntegrationTests`: the application role may only read the accounts and templates |
| R3 | `DevSeedTests`: both dev tenants have the accounts and four templates, and the file is marked. `ApplicationStartupTests`: migrations alone load none |
| R4 | `LedgerPostingIntegrationTests`: a balanced posting returns its number, and the product selects the control account. `PostingTests`: required parts |
| R5 | `LedgerPostingIntegrationTests`: versions effective the day before, on and after the business date |
| R6 | `LedgerPostingIntegrationTests`: posting without a transaction fails; after a rejection that the caller catches, including one for a zero amount, the caller's own row is not saved |
| R7 | `LedgerPostingIntegrationTests`: a retry returns the number with `alreadyPosted` true, also on a later business date and with RAK lines; a different amount, branch, reference, product or type is rejected. `LedgerPostingProperties`: of concurrent calls with one key, exactly one reports a new journal |
| R8 | `LedgerPostingIntegrationTests`: the journal's recorded fields; no staff member inside a `TenantScope` throws `IllegalStateException` |
| R9 | `LedgerPostingIntegrationTests`: update and delete are refused for the application role and for the owner |
| R10 | `LedgerPostingIntegrationTests`: the database refuses a journal that is unbalanced overall, unbalanced in a branch, missing lines, or given lines later. `LedgerPostingProperties`: unbalanced postings leave no trace |
| R11 | `LedgerPostingIntegrationTests`: one case for each rejection, zero and negative amounts included |
| R12 | `JournalLinesTests`: one, two and three branches, and a branch that already balances. `JournalLinesProperties` and `LedgerPostingProperties`: every accepted journal balances in every branch |
| R13 | `LedgerPostingProperties`: numbers stay gapless across concurrent, rejected and rolled-back postings. `LedgerPostingIntegrationTests`: each tenant starts at 1 |
| R14 | `JournalLinesProperties`: the caller's amounts are kept exactly. `LedgerPostingIntegrationTests`: amount columns are `NUMERIC(19,2)` |
| R15 | `JournalApiIntegrationTests`: order, each filter and their combination, paging, bad filters, and no endpoint that writes |
| R16 | `JournalApiIntegrationTests`: HQ, ACCOUNTING and branch staff each see what they should; a journal of another branch gives the same 404 as an unknown one; the GL account filter does not reveal another branch's lines |
| R17 | `JournalApiIntegrationTests`: an audit record for a list, a view and a 404, under the caller's tenant |
| R18 | `LedgerPostingIntegrationTests` and `JournalApiIntegrationTests`: tenant B cannot read A's ledger, post with its templates, write into its journals or see its journals through the API; both tenants can use the same key and number. `TenancyTests` for the six tables |
| R19 | `LedgerPostingIntegrationTests` and `JournalApiIntegrationTests`: with no tenant, posting and inquiry throw `IllegalStateException`, even for invalid filters |
| R20 | The property tests above, which run as `cbs_app` against Postgres |

No golden test is needed: the ledger calculates nothing beyond adding debits and credits. An EOD scenario test comes with #21.
