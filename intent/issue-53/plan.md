# Plan: Tabungan wadiah: products, opening accounts, balances and movements

From: intent.md and spec.md (issue #53). C1 to C5 are all decided as option A.

Backend paths are under `backend/src/main/java/id/cbs/syariah/` unless they start with `db/`, which is under `backend/src/main/resources/`. Frontend paths are under `frontend/src/`.

## Files that change

### Database

`db/migration/V15__tabungan_wadiah.sql` (next free number). Every table has `tenant_id` first in its keys, forced row-level security with the `tenant_isolation` policy, and its grants narrowed as the spec lists.

- **`dps_approval`**: identity `id`, `subject_type`, `subject_id`, `fatwa`, `opinion_number`, `opinion_date`, `approved_by`, `business_date`, `approval_request_id`, `recorded_at`.
- **`tabungan_product_version`**: key `(tenant_id, product_code, version)`. `akad` is checked to be `WADIAH`. Minimums are `numeric(19,2)` and not negative. `dps_approval_id` is required, unique per tenant, and a foreign key.
- **`tabungan_account`**: key `(tenant_id, account_number)`, 12 digits. Foreign key to its product version. `balance >= 0`. `akad_confirmed` is checked to be true. Maker and checker must differ. Only `balance` can be updated.
- **`tabungan_movement`**: key `(tenant_id, account_number, sequence)`. Type (`CASH_DEPOSIT`, `CASH_WITHDRAWAL`, `REVERSAL`), signed `amount` that is not 0, `balance_after >= 0`, cash branch, business date, time, `journal_number`, who made it, `idempotency_key`, and `reverses`, the sequence it undoes. Unique per tenant: `idempotency_key`, `journal_number`, and `(account_number, reverses)`. The key is set exactly when `reverses` is not. For a reversal, `journal_number` is empty, because the reversal's number is not known yet when the ledger asks.
- **`tabungan_counter`**: as `customer_counter`.
- **Trigger before insert on `tabungan_movement`**: `sequence` and `balance_after` must follow from the movement before it, and a reversal must carry the exact opposite amount of a movement that is not a reversal itself.

Checks are named so that no message repeats a customer's data. The CIF number, branch and journal number have no foreign key, because their tables belong to other modules, as `customer.home_branch_code` has none. `dps_approval_id` is the exception: R3 asks the database to enforce it.

### `shariagovernance`

| File | Change |
|---|---|
| `DpsApprovals.java` (new, public) | `record(NewDpsApproval, ApprovalRequest, StaffUser)` in the caller's transaction, and `find(id)` |
| `NewDpsApproval.java`, `DpsApproval.java` (new, public) | What is recorded, and what is read back |
| `JooqDpsApprovals.java` (new) | The table |

`record` refuses a staff member without the DPS role, whatever the caller checked.

### `deposit`

| File | Change |
|---|---|
| `TabunganCash.java` (new, public) | The API for teller: `deposit(CashMovement)` and `withdraw(CashMovement)` return `MovementResult` |
| `CashMovement.java`, `MovementResult.java` (new, public) | Account number, `Money`, cash branch and key; journal number, balance afterwards, and whether it was a repeat |
| `MovementRefusedException.java` (new, public) | A fixed code: `ACCOUNT_NOT_FOUND`, `BELOW_MINIMUM_FIRST_DEPOSIT`, `BELOW_MINIMUM_BALANCE` or `IDEMPOTENCY_KEY_REUSED`. It always rolls back the caller |
| `CashMovements.java` (new) | R12 to R16 |
| `WadiahSubledger.java` (new) | `SubledgerTotals` and `SubledgerReversal` for `TABUNGAN_WADIAH` (R18 to R20) |
| `AccountNumbers.java` (new) | 11 digits from the counter and a Luhn digit |
| `JooqProducts.java`, `JooqAccounts.java`, `JooqMovements.java` (new) | The tables |
| `ProductRequests.java`, `ProductHandler.java`, `ProductController.java` (new) | R1 to R4 |
| `OpeningRequests.java`, `OpeningHandler.java`, `TabunganKind.java` (new) | R5 to R11 |
| `TabunganInquiry.java`, `TabunganController.java` (new) | R21, R22 |
| `TabunganContext.java`, `TabunganConfig.java`, `TabunganWebConfig.java`, `TabunganRoleInterceptor.java`, `TabunganErrorHandler.java` (new) | As in `customer`: dates and audit, the handlers, roles before the body is read, problem details with codes |
| Records for requests and views (new) | Each with a `toString` without customer data |

### Frontend

| File | Change |
|---|---|
| `deposit/` (new) | `types.ts`, `labels.ts`, `AccountsPanel.tsx` (R23), `OpenPage.tsx` (R23), `AccountPage.tsx` (R24) |
| `customer/CustomerPage.tsx` | Shows `AccountsPanel` under the record |
| `Screens.tsx` | `/customers/:cifNumber/tabungan/new` and `/tabungan/:accountNumber`, neither in the menu |
| `auth/useStaff.ts` | `checksRequests` includes `DPS`; who may open and see accounts |
| `approval/kinds.ts` | The three kinds of the spec, and their subjects |
| `api/messages.ts` | Texts for the new codes, including the refusal of a reversal |

### Dev data and documents

- `db/dev/R__dev_seed_tabungan.sql` (new): one synthetic product for each tenant in `synthetic_ledger_tenants`, with a synthetic DPS approval whose `approval_request_id` is 0, as no request made it.
- `db/dev/R__dev_seed.sql` and `infra/keycloak/cbs-realm.json`: `bprsa.dps1` and `bprsb.dps1`, branch 001, role `dps`.
- `CLAUDE.md`, `GLOSSARY.md` and ADR 0011, as the spec lists.

## How the harder parts work

- **A movement** (R12 to R16) runs in the caller's transaction, which must exist:
  1. Lock the account's row.
  2. Look for the idempotency key in the whole tenant. The same account, type, amount and cash branch is a repeat: return the first result. Anything else is refused.
  3. Check the minimums against the balance just locked.
  4. Call `Ledger.post`, with the account number as reference.
  5. Read the business date, then write the movement and the balance.

  The date is read after step 4 because the ledger then holds the journal counter, so EOD cannot move the date before the commit. Read earlier, the movement could carry a different date than its journal. If the ledger says it had already posted this key although step 2 found no movement, the call fails: journal and subledger differ, and hiding that would be worse.
- **The first deposit** (R13) is any deposit while the account has no other deposit that still stands. After a first deposit is reversed, the minimum applies again.
- **A retry at the same moment**: both calls wait for the same row, so the second sees the first's movement. The same key on two accounts at once is stopped by the ledger or by the unique key.
- **Undoing** (R19, R20): find the movement by journal number. None means do nothing. Lock its account, then refuse with `BALANCE_ALREADY_USED` if the balance would fall below 0. Otherwise add the opposite movement on the date the ledger gives. `WadiahSubledger` uses only the tables and `CurrentStaff`, so it does not need `Approvals`.
- **Totals** (R18) are the sum of balances per branch. EOD already holds postings when it asks, so nothing moves in between.
- **Opening** (R5 to R11). The subject is `TABUNGAN` with the CIF number and product code, which gives R11's 409. `after` holds what the checker sees: name, CIF number, customer type, risk level, branch, product code, version and terms. The handler reads the customer and the product again. A newer version gives `RECORD_CHANGED`. A customer who is now HIGH, on a request of the ordinary kind approved by someone without HQ, gives `RISK_LEVEL_CHANGED`.
- **A product** (R2, R3). `before` is the version in force, `after` the one asked for. The handler refuses with `RECORD_CHANGED` when the version in force is no longer `before`, records the DPS approval, and inserts the next version. The opinion's date may not lie after the business date.
- **An account of another branch** gets 404, and the attempt is audited and kept, as for customers.

## Order of work

Write each step's tests first and see them fail. Each step is one commit that builds and passes its own tests.

1. **The migration**, tested with direct inserts as `cbs_app` and as the owner (R3, R4, R15, R17, R20).
2. **Test stand-ins** (see below), so that the real product can register.
3. **DPS approvals and products** (R1 to R4).
4. **Opening** (R5 to R11).
5. **Movements, totals and reversals** (R12 to R20).
6. **Viewing** (R21, R22).
7. **Scenarios, properties and isolation** (R27, R28).
8. **Inbox, then the account screens** (R23 to R25).
9. **Dev data and documents.**

Then `./gradlew build`, `npm test`, `npm run lint` and `npm run build`, and the complete path of R28 in Chromium against the running application, with invented data. As no screen moves cash, that account shows a balance of 0. The movements list is checked in the browser with rows added to the dev database by hand. Last, spec-reviewer, security-reviewer and test-reviewer on the whole change. security-reviewer must PASS.

### Existing tests that change

- **Stand-ins for tabungan wadiah.** `EodTest` and `ReversalTest` each register a stand-in named `TABUNGAN_WADIAH`, and the application refuses two of one name. They move to a product `PRODUK_UJI`, which `LedgerTestData` adds with its own GL account, template and control account. Assertions in `eod/` that name `TABUNGAN_WADIAH` or `210.01` follow. What they prove stays the same.
- `TenancyTests` lists every table and seeds a row in each: five new tables and their keys.
- `DevSeedTests` lists the dev logins: one more for each tenant.
- `CustomerPage` now makes a second call, so the frontend tests that open a customer need an answer for it.
- `ApprovalsPage.test.tsx`: DPS starts at the list to check, and its table of kinds gains rows.

No other assertion changes. A failing one means the code is wrong.

## Risks

- **Step 5 is the riskiest.** It is the first real product on the ledger, EOD and reversals, which were proven only with stand-ins. If one of those interfaces does not fit, the change to it is made here and recorded in this plan.
- **Deadlock.** Movements and reversals both lock the account first and the counter last. A caller that moves cash in two accounts in one transaction must take them in order of account number; the Javadoc of `TabunganCash` says so.
- **Settling a refused reversal** (C4). A refused reversal leaves the request Pending. The customer's repayment is an ordinary deposit, which teller will provide, so until then such a case cannot be settled. It cannot arise either, because nothing can withdraw.
- **Terms are fixed at opening** (R4). A bank that raises its minimum balance has accounts under two sets of terms. Moving accounts to a newer version is out of scope.
- **A tenant without a DPS login** cannot activate a product (C2). Roles are given in Keycloak until issue #4 is built.
- **Ledger configuration.** A tenant that has a product but no journal template for it can open accounts, and its first deposit is refused by the ledger. Onboarding has to supply both.
- **Re-importing the realm** is needed for the new dev logins: `docker compose -f infra/docker-compose.yml up -d --force-recreate keycloak`.
- **Alternatives not taken.** Computing the balance from movements each time: every withdrawal would read the whole history. A balance without `balance_after` on each movement: a wrong balance could not be traced to the movement that caused it. Products in `shariagovernance`: it would have to know every product's terms.

## Proof

Backend tests are in `backend/src/test/java/id/cbs/syariah/deposit/` unless another module is named. They run against the real database as `cbs_app`.

| Requirement | Test that proves it |
|---|---|
| R1, R2 | `ProductApiIntegrationTests`: two products; minimums of 0; each missing or malformed field 400; an opinion dated after the business date 400; an unknown field such as a rate refused; every role but HQ 403 |
| R3 | `ProductApiIntegrationTests`: only DPS approves, never the maker, even with both roles; version and DPS approval appear together or not at all. `TabunganTableTests`: no version without an approval |
| R4 | `TabunganTableTests`: update and delete refused on both tables. `OpeningApiIntegrationTests`: an account keeps its version after a newer one |
| R5, R6 | `OpeningApiIntegrationTests`: individual and entity; other branch and unknown CIF both 404; unknown product and missing confirmation 400; roles |
| R7, C3 | `OpeningApiIntegrationTests`: supervisor of the branch and HQ approve; for HIGH a supervisor gets 403 and HQ approves; the maker never |
| R8 | `OpeningApiIntegrationTests`: date of approval, balance 0, the customer's branch. `TabunganTableTests`: fixed columns cannot change |
| R9 | `OpeningApiIntegrationTests`: newer version, and risk raised to HIGH, each 409 and still Pending; HQ may still approve the latter |
| R10 | `AccountNumberTests`: known Luhn examples; jqwik: every single mistyped digit is detected. `OpeningApiIntegrationTests`: numbers in sequence, none lost to a failed approval |
| R11 | `OpeningApiIntegrationTests`: second Pending request 409; a second account after approval |
| R12 | `CashMovementIntegrationTests`: balance, movement and journal; cash in another branch with RAK; a failure after the posting leaves none of them |
| R13 | `CashMovementIntegrationTests`: exactly at, and one sen below, each minimum; again after a reversed first deposit |
| R14 | `CashMovementIntegrationTests`: repeat of a withdrawal the balance no longer allows; repeat on a later business date; each difference refused; two identical calls at once move money once |
| R15 | `CashMovementIntegrationTests`: two withdrawals at once, of which one fits. `TabunganTableTests`: a negative balance refused |
| R16 | `eod/PostingsHeldIntegrationTests`: refused with `PostingsHeldException` and nothing kept; allowed after the run; date of movement and journal equal when EOD starts at the same time |
| R17 | `TabunganTableTests`: no update or delete, no wrong balance or gap. `CashMovementIntegrationTests`: every field, and the balance on a past date |
| R18 | `TabunganEodScenarioTests`: EOD completes; a balance changed by hand makes it fail on `TABUNGAN_WADIAH` |
| R19, C4 | `TabunganReversalIntegrationTests`: deposit and withdrawal undone; below the minimum allowed; below 0 refused with its code, nothing changed, still Pending; on a later date |
| R20 | `TabunganReversalIntegrationTests`: two at once undo once; a journal without a movement is reversed and changes no balance. `TabunganTableTests`: a second undo refused |
| R21 | `TabunganAccessTests`: every role, own and other branch, for each endpoint; platform operator |
| R22 | `TabunganInquiryIntegrationTests`: list, terms, order, pages, date range, bad parameters |
| R23, R24 | `deposit/OpenPage.test.tsx`, `deposit/AccountPage.test.tsx`, `customer/CustomerPage.test.tsx`: what each role is offered, the text on bonus, the box not ticked in advance, what is sent, what follows, no cash button |
| R25 | `approval/ApprovalsPage.test.tsx`: each kind, before beside after, DPS at the list to check. `api/messages.test.ts`: each code |
| R26 | `TabunganAuditTests`: each action with actor, subject and request id |
| R27 | `TabunganTenantTests`: B cannot see, open, move, approve or undo A's; both have the same account number, and each call reaches only its own; no tenant throws |
| R28 | `TabunganProperties` (jqwik) and `TabunganEodScenarioTests`, with the browser run reported in the PR |
| C1, C2, C5 | C1: the scope of this plan. C2: R3's tests. C5: R22's tests, and storage and console stay free of it by `test/setup.ts` |
| Module boundaries | `ModularityTests`, and `SystemAccessTests` unchanged |

## Built differently

- **The database also compares each balance with the movements.** By the time a transaction commits, an account's balance must be that after its last movement, whoever writes it. A balance changed by hand is therefore refused at once, so the test of R18 makes EOD fail with a journal that no account knows of instead.
- A movement may not be dated before the one before it, which the database checks too.
- `DpsApprovals.record` takes the Approval Request's id inside `NewDpsApproval` and not the request itself, so `shariagovernance` does not depend on `approval`.
- There are no classes `ProductHandler` and `OpeningHandler`. `Products.activate` and `AccountOpening.open` apply the change, and `TabunganApprovalHandler` registers them for each `TabunganKind`, as `customer` does.
- A field that a product does not have, such as a rate, is refused under the name `other`.
- R16 is proven in `CashMovementIntegrationTests` and not in `eod`, because it needs an account. Those tests set the date and EOD's flag themselves, at the moments that matter, instead of racing a real run.
- The test product `PRODUK_UJI` is added by `LedgerTestData.testProduct`, only for the tests that need it.
- The code was written in fewer, larger commits than the steps above, with most tests after the code they cover.
