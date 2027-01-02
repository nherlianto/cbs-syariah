# Plan: Journal reversals through maker-checker

From: intent.md and spec.md (issue #20). C1 to C3 are all decided as option A.

Backend paths are under `backend/src/main/java/id/cbs/syariah/ledger/` unless they start with `db/`, which is under `backend/src/main/resources/`. Frontend paths are under `frontend/src/`.

## Files that change

### Database

`db/migration/V14__journal_reversal.sql` (next free number):

- **`journal.reverses`**, a `bigint`, empty for every ordinary journal. Foreign key `(tenant_id, reverses)` to `journal (tenant_id, number)`, unique `(tenant_id, reverses)`, and a check that it is lower than the journal's own number.
- **The key of a reversal.** A check that a journal's `idempotency_key` starts with `REVERSAL:` exactly when `reverses` is set.
- **Trigger before insert on `journal`.** When `reverses` is set, the original must not be a reversal itself, and transaction type, product, template version, reference and line count must equal the original's.
- **Trigger after insert on `journal_line`**, once per statement like `journal_line_balanced`. Each line of a reversal must match the original's line with the same number: same role, GL account, branch, amount and `added_by_ledger`, opposite side.

Messages name journal numbers only. Grants, row-level security and the existing triggers stay as they are.

### Backend

| File | Change |
|---|---|
| `SubledgerReversal.java` (new, public) | The interface for keepers: `name()`, which is the product code for a product, and `undo(ReversedJournal)` |
| `ReversedJournal.java` (new, public) | What a keeper is told: the original's number and reference, and the reversal's business date |
| `ReversalRefusedException.java` (new, public) | How a keeper refuses, with a fixed code |
| `ReversalController.java`, `ReversalErrorHandler.java`, `ReversalWebConfig.java` (new) | The endpoint, its problem details with codes, and the role check before the body is read |
| `ReversalRequests.java` (new) | Checks the journal and makes the Approval Request |
| `ReversalHandler.java` (new) | The `ApprovalHandler` for `JOURNAL_REVERSAL` |
| `ReversalCheck.java` (new) | The checks that asking and approving share: the journal exists, is not a reversal, is not reversed |
| `Reversals.java` (new) | Asks the keepers, then posts the reversal. Refuses to start when a `SubledgerTotals` product has no keeper of that name, or two keepers share a name |
| `JooqJournals.java` | Reads an original with all its lines, and inserts a journal with `reverses`. `NewJournal` takes transaction type, product and version instead of a template |
| `PostingService.java` | Only follows the change to `NewJournal` |
| `Posting.java` | Refuses an idempotency key that starts with `REVERSAL:` |
| `JournalView.java`, `JooqJournalQueries.java` | `reverses` and `reversedBy`, both empty or a journal number |
| `SubledgerTotals.java` | Javadoc: a product also needs a `SubledgerReversal` |

### Frontend

| File | Change |
|---|---|
| `approval/kinds.ts` | `JOURNAL_REVERSAL`: "Pembalikan jurnal", with the original's values, one section per line, and the reason. A journal's subject reads "Jurnal 123" |
| `approval/ApprovalDetail.tsx` | A kind may show `before` and `after` as one description instead of a comparison, because a reversal changes none of the original's values. `consequence` receives the whole request, so that it can name the journal |
| `auth/useStaff.ts` | `checksRequests` includes `ACCOUNTING` |
| `api/messages.ts` | Texts for `ALREADY_REVERSED`, `IS_A_REVERSAL` and `POSTINGS_HELD` |

### Documents

ADR 0013 and `CLAUDE.md`, as the spec lists. `CLAUDE.md` also names the rule for keepers next to the one for `SubledgerTotals`.

## How the harder parts work

- **Asking** (R1 to R4). An interceptor on `/api/journals/*/reversals` refuses other roles before the body is read. Inquiry on the same path prefix stays open to all staff. Then `ReversalCheck`, then `Approvals.request` with subject type `JOURNAL` and the number. `aboutUsername` is the poster when `posted_by_kind` is `STAFF`, and empty otherwise. No branch is given.
- **Approving** (R7 to R10, R12). Everything runs in the approval's transaction: `ReversalCheck`; then every keeper, sorted by name so that two reversals ask in the same order; then `lockCounter()`; then `ReversalCheck` again, and the business date with `eod_running`. If EOD is running, or the date differs from the one the keepers were told, the answer is `POSTINGS_HELD`. Then insert, then audit.
- **Refusals** become `ApprovalConflictException` with their code. It rolls back the approval, the keepers' changes and the journal together, and the request stays Pending.
- **The lines** (R8) are copied from the original's rows, with the side swapped. `JournalLines` is not used, so neither today's template nor today's RAK account plays a part.
- **Posting again after a reversal** (R13) needs no code. `post` finds the original by its key, as before.
- **No circle between beans.** `Approvals` needs every handler, so `ReversalHandler` must not need `Approvals`. That is why asking, approving and the shared checks are separate classes, as in `eod`.

## Built differently

- `JooqJournals.insertReversal` copies the original's rows in the database with the sides swapped. `NewJournal` and `PostingService` therefore did not change.
- `ReversalCheck` reads the journal through `JooqJournalQueries`, whose answer already holds the links and what the checker sees.
- `ReversalConflictException` (new) carries the reasons that the plan lists as codes.
- The audit record `JOURNAL_REVERSED` has the original as its subject.
- `LedgerPostingIntegrationTests` lists every foreign key of the ledger, so it gained the new one. `TenancyTests` gained the new unique key.
- The tests' keepers leave their notes as rows in `branch`, as an existing test does, and not in tables of their own, because `TenancyTests` checks every table of the shared test database.
- The code was written in fewer, larger commits than the steps below, with most tests after the code they cover.
- Asking checks the journal a second time after it has made the request, because an earlier request may be approved in between.

## Order of work

Write each step's tests first and see them fail. Each step is one commit that builds and passes its own tests.

1. **The migration**, tested with direct inserts as `cbs_app` and as the owner (R8, R10, R11).
2. **Posting a reversal**: `JooqJournals`, `Reversals`, keepers, the reserved key and the startup check (R7 to R10, R13).
3. **Inquiry** (R14).
4. **Asking and approving**: endpoint, handler and audit (R1 to R7, R12, R15, R17).
5. **Scenarios and properties** (R18).
6. **Inbox** (R16).
7. **Documents.**

Then `./gradlew build`, `npm test`, `npm run lint` and `npm run build`, and one reversal in the running application. No product posts journals yet, so the original is inserted into the dev database by hand for this check only: ask through the API, approve in the inbox in Chromium, and see both journals linked in the inquiry. Last, spec-reviewer, security-reviewer and test-reviewer on the whole change. security-reviewer must PASS.

### Existing tests that change

- `EodTest.Wadiah` also becomes a keeper, because the application no longer starts without one.
- `ApprovalsPage.test.tsx` expects ACCOUNTING to start at "Permintaan saya". R16 makes that "Perlu saya periksa". Its table of kinds gains a row.
- `JournalApiIntegrationTests`: the two new fields, if it compares whole objects.

No other assertion changes. A failing one means the code is wrong.

## Risks

- **Step 2 is the riskiest.** It is a second way to write a journal, beside `Ledger.post`. It shares the counter and the insert with it, and the database checks the result independently. The existing ledger tests must pass unchanged.
- **Deadlock.** A reversal locks the approval row, then the keepers' rows, then the counter. `Ledger.post` callers lock their subledger first and the counter last, which is the same order. A keeper must lock several accounts in the same order as its module does when posting; the Javadoc says so.
- **No real keeper exists yet** (C2). The interface is proven only against a synthetic one, so the first product may need to adjust it. A keeper that wrongly does nothing leaves a mismatch, which the next EOD reports.
- **Very long journals.** The Approval Request stores every line of the original. A month's bagi hasil in one journal could hold thousands, and the inbox lists whole requests. Nothing posts such a journal yet. The profit-sharing issue has to decide how it splits its journals.
- **Two people only** (C3). If the poster is one of only two people who may check, and the other one asks, nobody can approve. The maker then withdraws the request and the poster asks instead.
- **A maker who changes role.** Every kind of request stays visible to its maker. Someone who leaves ACCOUNTING or HQ still sees the journals in the requests they made, also of other branches.
- **Alternatives not taken.** Building the reversal through `Ledger.post` with templates of its own: today's template may differ from the original's. Events instead of an interface for keepers: a product that forgot to listen would go unnoticed. Forbidding reversal when no keeper recorded the journal: that is exactly the mismatch which needs correcting.

## Proof

Backend tests are in `backend/src/test/java/id/cbs/syariah/ledger/` unless another module is named. They run against the real database as `cbs_app`.

| Requirement | Test that proves it |
|---|---|
| R1 | `ReversalApiIntegrationTests`: 202 and nothing posted, for ACCOUNTING and for HQ; 403 for every other role, also with a bad body or an unknown number |
| R2 | `ReversalApiIntegrationTests`: missing, blank, 501 characters and a control character 400; 500 characters accepted |
| R3 | `ReversalApiIntegrationTests`: a journal of another branch, of several branches, and of a closed date; 404 for an unknown number |
| R4 | `ReversalApiIntegrationTests`: each 409 with its code; asking again after rejection, withdrawal and expiry |
| R5 | `ReversalApiIntegrationTests`: ACCOUNTING of another branch and HQ see and approve; maker, poster, and other roles 403; the poster's list leaves it out; a journal posted by EOD can be checked by anyone with the role |
| R6 | `ReversalApiIntegrationTests`: the request holds every value of the original and the reason, amounts as text |
| R7 | `ReversalIntegrationTests`: posted on the date of approval, not of asking; next number; checker as poster; a failure after the insert leaves no journal, no used number, and a Pending request |
| R8 | `ReversalIntegrationTests`: one branch, and several with RAK; the template and the RAK account changed in between. `ReversalTableTests`: the database refuses a changed side, amount, account, branch or role, and a missing line |
| R9 | `ReversalIntegrationTests`: two keepers both undo, with changes of their own; one refuses and neither change stays. `eod/EodScenarioTests`: one that recorded nothing |
| R10 | `ReversalIntegrationTests`: two attempts at once give one reversal. `ReversalTableTests`: a second reversal, and the reversal of a reversal, refused by the database |
| R11 | `ReversalIntegrationTests`: the original's rows are equal before and after |
| R12 | `eod/PostingsHeldIntegrationTests`: 409 while a run is active, still Pending, then approved on the next date; asking is possible meanwhile |
| R13 | `ReversalIntegrationTests`: a repeat of the original's posting returns it and posts nothing; a new key posts. `PostingTests`: the reserved key is refused |
| R14 | `JournalApiIntegrationTests`: both links in the list and in the single journal; branch staff see both journals with their own lines only; a journal of other branches stays 404 |
| R15 | `ReversalApiIntegrationTests`: each audit record with actor, request id, numbers and reason |
| R16 | `approval/ApprovalsPage.test.tsx`: label, subject, every line, the reason, the consequence; ACCOUNTING starts at the list to check and can approve; the three new codes |
| R17 | `ReversalTenantTests`: tenant B cannot ask for, see or approve A's; the same number in both tenants affects only B's own; B's keeper is asked for B only; no tenant throws |
| R18 | `ReversalProperties` (jqwik): every balance returns to what it was. `eod/EodScenarioTests`: a mismatch corrected by a reversal, after which the next run completes; a journal of a closed date reversed, with its snapshot unchanged |
| C1 | R3's and R5's tests |
| C2 | R9's tests, and `ReversalStartupTests`: a product without a keeper, and two keepers of one name, stop the start |
| C3 | R5's tests |
| Module boundaries | `ModularityTests`, and `SystemAccessTests` unchanged |
