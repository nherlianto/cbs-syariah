# Spec: Journal reversals through maker-checker

From: intent.md (issue #20).

The requirements are written for the recommended option of each area of concern. If another option is chosen, they change before this is merged.

Terms used below, beyond `GLOSSARY.md`:

- **Original**: the journal that a reversal offsets.
- **Poster**: the staff member named on the original as having posted it.
- **Keeper**: a module that keeps balances or other records of its own beside the journals, such as a product's subledger.

## Requirements

**Asking**

- **R1.** `POST /api/journals/{number}/reversals` with a `reason` posts nothing. It makes an Approval Request and returns 202 with its id. Only ACCOUNTING or HQ may ask. Anyone else gets 403 before the body or the number is looked at. (Criterion 1)
- **R2.** The reason is required: 1 to 500 characters, not blank, without control characters. Otherwise 400. (Criterion 1)
- **R3.** ACCOUNTING and HQ may ask for any journal of their tenant, whatever its branches and business date (C1). A number that does not exist in the tenant gets 404. (Criterion 1)
- **R4.** Each of these gets 409 with its own `code`: the journal is already reversed, the journal is itself a reversal, or a request to reverse it is already Pending. After a request is rejected, withdrawn or expired, a new one may be made. (Criterion 3)

**Checking**

- **R5.** ACCOUNTING and HQ of the same tenant see and may check reversal requests. The maker may not check it. Neither may the poster, who does not find it in the list of requests to check (C3). (Criterion 4)
- **R6.** The checker sees the original as it was posted (number, business date, transaction type, product, reference, poster, every line) and the reason. (Criterion 4)

**Reversing**

- **R7.** Approving posts one reversal journal, in the same transaction as the approval. It carries the current business date at the time of approval, the next journal number, and the checker as the staff member who posted it. (Criterion 2)
- **R8.** The reversal has exactly the lines of the original, in the same order, with the same role, GL account, branch and amount, and the opposite side. This includes the RAK lines that the ledger added. Accounts come from the original's lines, not from the template in force today, which may have changed. (Criterion 2)
- **R9.** In the same transaction, every keeper undoes what it recorded for the original, or refuses. A refusal rolls everything back: nothing is posted, the request stays Pending, and the checker gets 409 with the keeper's code (C2). (Atomic posting)
- **R10.** A journal is reversed at most once, also when two attempts arrive together, and a reversal is never reversed. Both are checked again at approval. The database refuses them too, as it refuses a reversal whose lines do not offset the original. (Criterion 3)
- **R11.** The original is not changed in any way. (ADR 0003)
- **R12.** While EOD runs, an approval gets 409 and the request stays Pending. It can be approved once EOD has ended, and then posts on the business date current at that time. Asking is still possible. (ADR 0013)
- **R13.** Repeating the original's posting with its idempotency key after the reversal still returns the original and posts nothing. The correct entry is a new posting with a key of its own. No posting can use the key of a reversal. (ADR 0013)

**Inquiry**

- **R14.** Both journal endpoints show, on each journal, the number of its reversal and the number of the original it reverses, where there is one. Who may see which journals and lines does not change. A reversal has lines in the same branches as its original, so whoever sees one sees the other. (Criterion 5)

**Audit, inbox and isolation**

- **R15.** An applied reversal writes a `JOURNAL_REVERSED` audit record under the checker, with the Approval Request id, both journal numbers and the reason. The request and its decision are audited as for every kind.
- **R16.** The approval inbox shows this kind in Bahasa Indonesia, with the original's lines, the reason and what approving does. ACCOUNTING gets the list of requests to check, which it does not have today. Every new problem `code` has its text.
- **R17.** Tenant B cannot ask for, see, check or cause a reversal of tenant A's journal, and gets 404 for its number unless B has a journal with that number. That journal is then B's own. With no tenant, `IllegalStateException`. (Criterion 6)
- **R18.** Each requirement has a test that fails without it. A jqwik property test posts random journals in one or more branches, reverses them, and checks that every GL account in every branch is back at its earlier balance. An EOD scenario test covers a control-account mismatch that fails EOD, is corrected by a reversal, and lets the next run complete. Another reverses a journal of a closed date and checks that its snapshot is unchanged. (Criterion 6)

## Design

### Modules

Everything new lives in `ledger`, which starts to depend on `approval`. `approval` does not depend on `ledger`, so there is no circle.

| API | Purpose |
|---|---|
| `ledger`: an interface for keepers | R9. Given the original's number and reference and the reversal's business date, it undoes what the module recorded for that journal, does nothing if it recorded nothing, or refuses with a fixed code |
| `ledger`: `ApprovalHandler` for kind `JOURNAL_REVERSAL` | R5 and R7 |

`Ledger` gets no public method to reverse. A module cannot post a reversal without an approval.

### Keepers

The ledger asks every keeper about every reversal, because one journal can touch several, such as a murabahah instalment paid from a tabungan. No production module is a keeper yet, so the tests supply one.

A product that reports its totals to EOD (`SubledgerTotals`) but cannot undo a journal would leave its control account wrong after a reversal. The application therefore refuses to start when such a product exists.

"Did nothing because it recorded nothing" is a normal answer. It covers a journal that reached the GL without its subledger change, which is a mismatch that EOD reports and only a reversal corrects.

### Applying a reversal

1. Check that the original exists, is not a reversal and is not reversed.
2. Ask the keepers to undo.
3. Take the tenant's journal counter, as `post` does, so that reversals, postings and the start of EOD wait for each other.
4. Check again that it is not reversed, and that EOD is not running and the business date has not moved.
5. Insert the reversal and publish the audit record.

The counter comes after the keepers because postings change their subledger first and take the counter last. Any other order could deadlock.

### The Approval Request

Its subject is the journal number, so the existing rule of one Pending request per subject gives the third case of R4. The staff member it is about is the poster, which makes the `approval` module and the database enforce C3. For a journal posted by EOD it is about nobody. It has no branch (C1). `before` holds R6's view of the original, with amounts as text, and `after` holds the reason.

### Tables

One migration, the next free version (V14 today). No new table.

| Table | Change |
|---|---|
| `journal` | The number of the original, empty for every other journal. Foreign key to `journal` and unique, both with `tenant_id` |

A reversal keeps the original's transaction type, product, template version and reference, so that filters by reference find both. Database triggers check R10. Privileges stay as they are: read and insert only.

### Endpoint

`POST /api/journals/{number}/reversals` with `reason`.

| Status | `code` | When |
|---|---|---|
| 202 | | `approvalRequestId` |
| 400 | `INVALID` | R2, or a number that is not one |
| 403 | | R1 |
| 404 | `NOT_FOUND` | R3 |
| 409 | `ALREADY_REVERSED`, `IS_A_REVERSAL`, `PENDING_REQUEST_EXISTS` | R4 |

Approving adds 409 `POSTINGS_HELD` (R12), `ALREADY_REVERSED`, and the codes of keepers. The plan aligns the names with codes that exist already.

### Decision records

The build stage amends **ADR 0013** (keepers, what a reversal copies, the poster) and the line in **`CLAUDE.md`** on what ACCOUNTING sees (C1). It adds to `CLAUDE.md` that a product with a subledger must also be able to undo a journal.

## How each constraint is met

| Constraint | Met by |
|---|---|
| Every row has a tenant | The new keys include `tenant_id`; forced row-level security on `journal` is unchanged |
| Every transaction is tenant-scoped; no tenant is an error | R17 |
| Isolation is tested | R17, R18 |
| Atomic posting | R7, R9 |
| Append-only | R11 |
| Balanced | R8, R10. The existing triggers check the reversal like any journal |
| Templated | R8: the accounts are those the template gave the original. None is named in code |
| Money | R8 copies posted amounts. Nothing is calculated or rounded |
| Business date | R7, R12 |
| Ta'zir never goes to income | R8: reversing a ta'zir journal takes it back out of dana kebajikan and touches no other account |
| Other sharia rules | Not touched. Nothing is accrued, distributed or charged |
| Every action is audited | R15 |
| Staff see only their own branch | R14, with the exception in C1 |
| Platform operator never sees customer data | `/api/journals` is outside `/api/platform/**`, so their token is refused |
| Sensitive actions need maker-checker | R1, R5 |
| Customer data stays in Indonesia | Not affected. Exception messages and logs carry journal numbers and codes, never amounts, references or the reason |
| Screens in Bahasa Indonesia | R16 |
| Golden tests | No calculation, so no signed-off figure is needed |

## Out of scope

- A screen to find a journal and ask for its reversal. Until there is one, asking goes through the API, and only the approval is on a screen.
- Reversing part of a journal, or several at once (ADR 0013).
- Posting the correct entry afterwards. That is an ordinary posting of the product's module.
- When a product refuses, for example because the customer has already withdrawn the money. Each product's own spec decides that.
- Reversals without a checker. ADR 0009 has a failed outgoing transfer reversed automatically, while ADR 0013 makes every reversal an Approval Request. The transfer issue has to settle that.

## Dependencies

#19, #5 and #21 are on `main`.

## Areas of concern

C1. **ACCOUNTING acts on every branch's journals.** The issue lets ACCOUNTING ask for and check reversals. `CLAUDE.md` lets ACCOUNTING see other branches in journal inquiry only, and an Approval Request limited to a branch is hidden from other branches. One journal can also fall in several branches.
- Option A (recommended): extend the exception to reversals. ACCOUNTING may ask for and check the reversal of any journal of its tenant. They can already read all of these journals, and an accountant at the head office corrects branches' mistakes.
- Option B: ACCOUNTING only for journals that fall entirely in their own branch, and HQ for the rest. This keeps the rule as written, but most corrections then need two HQ staff.

Owner: compliance
Decision: pending

C2. **What happens to the customer's balance.** The issue speaks only of the journal. A journal for a cash deposit has also changed a tabungan's balance. Reversing the journal alone would make the subledger differ from its control account, and EOD would fail.
- Option A (recommended): the product undoes its part in the same transaction, or refuses, and then nothing is reversed. The ledger defines how it asks, and every future product must answer.
- Option B: reverse the GL only, and correct the customer's balance separately. It is less work now, but it breaks the rule that both change together, and the two can differ in between.
- Option C: refuse here any journal of a product with a subledger, and let each product build its own reversal. Each product has full control, but the rules on approval and on reversing once are then built again for every product.

Owner: accounting
Decision: pending

C3. **Whether the staff member who posted the journal may check its reversal.** The issue excludes only the maker.
- Option A (recommended): the poster may ask for the reversal, but not check it. Someone who did not post the journal then always looks at it. This needs no extra work, because the approval module already has such a rule. In a tenant with only two people who may check, the poster has to be the one who asks.
- Option B: follow the issue literally. The poster may approve a colleague's request to reverse their own journal.

Owner: compliance
Decision: pending
