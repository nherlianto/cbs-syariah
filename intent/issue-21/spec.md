# Spec: EOD foundation: business date, GL snapshots and the control-account check

From: intent.md (issue #21).

The requirements follow the decisions recorded under Areas of concern.

Terms used below, beyond `GLOSSARY.md`:

- **Run**: one attempt to close one business date of one tenant.
- **Closing date** and **next date**: the business date a run closes, and the one it opens.
- **Snapshot**: the balance of one GL account in one branch at the end of a business date.
- **System actor**: the named process, here `EOD`, that acts when no staff member does.

## Requirements

**Starting a run**

- **R1.** `POST /api/eod/runs` takes the closing date and the next date, starts nothing, and returns 202 with an Approval Request id. Only HQ may ask (403), and only HQ other than the maker may approve. (Criterion 6)
- **R2.** The closing date must be the tenant's current business date (409 if not, so that an old screen cannot close the wrong day). The next date must be 1 to 14 days later (400) (C1). While a run is active the request gets 409. All of this is checked again at approval. (Criteria 2, 6)
- **R3.** Approving starts the run. Holding the tenant's postings and marking the run as started commit together with the approval. The steps then run in the background, so the approval answers at once. (Criteria 2, 6)
- **R4.** A tenant has at most one active run, also when two starts arrive together. Different tenants' runs can be active at the same time, and one never waits for another to finish. (Criterion 2)

**Holding postings**

- **R5.** While a tenant's run is active, `Ledger.post` refuses that tenant's postings, and the caller's transaction rolls back. Other tenants post as usual. Only the run's own system actor may post, and its journals carry the closing date. (Criterion 2, ADR 0013)
- **R6.** No posting slips past the start. One already in progress when a run starts either commits before the run reads anything, or is refused. A posting that read the business date before a run and continues after it is refused, never posted on a closed date. (Criterion 2)

**Steps, in this order**

- **R7.** *Snapshot.* Writes the balance at the closing date for every GL account and branch that has ever had a journal line, including balances that are back to zero. It equals the previous snapshot plus the lines since. (Criterion 3)
- **R8.** *Control accounts.* For each product and branch, compares the subledger total that the product's module reports with the snapshot of its control account. A total or a balance that is missing counts as zero, so a control account with a balance but no subledger behind it is a mismatch, and so is a subledger with no control account. Any mismatch fails the run. All mismatches are reported, not only the first. (Criterion 4)
- **R9.** *Advance.* In one transaction, sets the business date to the next date, completes the run, releases postings, and expires every Approval Request whose last decision date has passed. It happens only when every earlier step succeeded. A request that someone is deciding at that moment is left, and expires when next touched, as today. (Criterion 5; the sweep comes from ADR 0011)

**Failing and running again**

- **R10.** When a step fails, the business date stays, the run is marked failed with a fixed code and, for R8, its mismatches, and postings are released so that the cause can be corrected (C3). (Criteria 4, 5)
- **R11.** A date whose run failed is closed by asking again through R1, with a new approval. Every step runs again from the start and replaces what the failed run wrote, so postings made in between are included. The result is the same as if the failed run had never happened. (Criterion 5)
- **R12.** Asking again for a date that is already closed gets 409 and changes nothing. (Criterion 5)
- **R13.** When the application stops during a run, the run shows as interrupted, and postings stay held until HQ runs the date again under R11. A run that is still working can never be taken for an interrupted one. A run that has been replaced can no longer change anything. (Criterion 5)

**Balances**

- **R14.** `Ledger` gives the current balance per GL account and branch: the last snapshot before the current business date, plus the lines since. It is correct on a tenant's first day, when there is no snapshot, and after a failed run. (Criterion 3)
- **R15.** The application cannot change or delete the snapshots of a closed date. The database refuses it. (ADR 0013: a closed date's balances never change)

**Viewing**

- **R16.** `GET /api/eod` gives HQ the current business date and the latest run. `GET /api/eod/runs` lists runs, newest first and paged. A run shows its dates, status, start and end times, Approval Request id, failure code and mismatches. Other roles get 403. (Follows from criteria 4 and 6)
- **R17.** The approval inbox names this kind of request in Bahasa Indonesia, shows both dates, and lets HQ decide it. Today it can only display a kind it does not know. (Criterion 6)

**Audit**

- **R18.** Starting, completing, failing and interrupting a run are audited with the Approval Request id. So is each expiry from R9, with the id of the expired request. What the run does itself is recorded under the system actor (C2). Views are audited under the staff member. (`CLAUDE.md`, and the comment on the issue)
- **R19.** A journal records whether a staff member or the system actor posted it. Posting with neither still throws `IllegalStateException`. Existing journals and audit records keep their meaning. (ADR 0013)

**Isolation and tests**

- **R20.** Tenant B can neither see nor affect tenant A's runs, snapshots, control accounts or business date. With no tenant, the module APIs throw `IllegalStateException`. (Tenancy invariants)
- **R21.** A test lists the classes allowed to use `TenantScope` or the system actor, and fails when another one does. (Left for EOD by issue #16, C1)
- **R22.** Every requirement has a test that fails without it. Scenario tests cover three or more consecutive business dates, including: a mismatch, its correction and a second run; an interruption and a second run; and a run for tenant A while tenant B keeps posting. A jqwik test checks that, for random postings over several dates, each snapshot equals the sum of all lines up to its date. (Criterion 7)

## Design

### Modules

`audit`, `approval` and `ledger` read the business date from `eod` today. EOD now needs all three, which would make a dependency cycle that `ModularityTests` refuses. So the business date moves to a small module of its own:

| Module | Owns | Depends on |
|---|---|---|
| `businessdate` (new) | The business date and whether the day is being closed. `BusinessDates` moves here unchanged, beside the operations that hold, release and advance, which only `eod` calls | `security` |
| `eod` | Runs, the order of the steps, the endpoints, and the approval handler for `EOD_RUN` | `businessdate`, `ledger`, `approval`, `audit`, `security` |
| `ledger` | Snapshots, control accounts, balances and the comparison | as today, with `businessdate` in place of `eod` |

The table `business_date` keeps its name and rows.

### Public APIs

| API | Purpose |
|---|---|
| `ledger`: `SubledgerTotals` | Implemented by each product module: its product code, and its total per branch with a side. No production class implements it yet, and the tests supply one |
| `ledger`: balances, snapshot and comparison | R14 for any module; R7 and R8 for `eod` |
| `ledger`: `PostingsHeldException` | R5 and R6, separate from other rejections so that a product can tell its user that EOD is running |
| `approval`: expire overdue requests | The sweep in R9 |
| `security`: system actor | Background work names itself when it enters a `TenantScope`. Without a name, it can neither post nor write an audit record, as today |

No step interface for products is added. The first product that needs one (accruals, maturities) adds it, and its step runs before the snapshot. It will receive both dates, because days between them, such as a weekend, must still be accounted for.

### Starting safely

`Ledger.post` holds the tenant's `journal_counter` row until its transaction ends. Starting a run takes the same row before it sets `eod_running`, so it waits for postings in progress. `post` checks `eod_running` and the business date again once it has the row, which closes the gap noted in the plan of issue #19.

A working run holds a database lock that the database itself releases if the process dies. That is how R13 tells an interrupted run from a slow one. The advance and the release also check that the run is still the tenant's active one.

### Spring Batch

`spring-boot-starter-batch-jdbc` runs the steps. Flyway creates its tables in a schema of their own, and neither automatic schema creation nor starting jobs at startup is enabled. Each run is a new job instance, because R11 repeats every step rather than resuming. The record that staff see is `eod_run`, not Batch's tables (C4).

### Tables

One migration, the next free version (V13 today). Each table below has `tenant_id` first in its keys and forced row-level security.

| Table | Key | Holds | Application role may |
|---|---|---|---|
| `eod_run` | id | closing and next date, status, times, Approval Request id, failure code, mismatches | read, insert, update of the outcome only |
| `gl_balance_snapshot` | business date, GL account, branch | balance `NUMERIC(19,2)`, debits minus credits | read, insert, and change only for a date not yet closed |
| `control_account` | product | GL account, used by one product only | read |
| `business_date` (existing) | tenant only | unchanged | read and update; insert and delete are revoked |
| `journal`, `audit_record` (existing) | unchanged | who acted may now be the system actor | unchanged |

Partial unique indexes allow one active run per tenant and one completed run per closing date. The synthetic dev and test data gains control accounts for the MVP products.

### Endpoints

| Request | Result |
|---|---|
| `POST /api/eod/runs` with `businessDate`, `nextBusinessDate` | 202 with `approvalRequestId`; 400, 403 or 409 |
| `GET /api/eod` | 200 with the business date and latest run; 403 |
| `GET /api/eod/runs?page&size` | 200 with a page, `size` 20 by default and 100 at most; 400 or 403 |

Errors are problem details with a `code`. Statuses are `RUNNING`, `COMPLETED`, `FAILED` and `INTERRUPTED`. Amounts are returned as text.

### Audit actions

`EOD_STARTED` (under the checker), `EOD_COMPLETED`, `EOD_FAILED`, `EOD_INTERRUPTED`, `EOD_VIEWED` and `EOD_RUN_LISTED`. Expiries keep `APPROVAL_REQUEST_EXPIRED`.

### Decision records

The build stage amends **ADR 0006** (the `businessdate` module, the next date, what a failed run does), **ADR 0008** (Batch's tables), **ADR 0011** (the sweep) and **ADR 0013** (the system actor, control accounts). It updates the module list and EOD lines of **`CLAUDE.md`**.

## How each constraint is met

| Constraint | Met by |
|---|---|
| Every row has a tenant | The tables above. Batch's own tables are the exception in C4 |
| Every transaction is tenant-scoped | The run enters `TenantScope` with the tenant taken from `CurrentTenant.require()` in the approval's transaction |
| No tenant is an error | R20 |
| Configuration is per tenant | `control_account`, the business date and runs all belong to one tenant |
| Isolation is tested | R4, R20, R22 |
| Atomic posting | R5: a refused posting rolls back the caller's subledger change |
| Append-only | No journal is changed. R15 protects closed snapshots |
| Balanced, templated | Unchanged. Control accounts come from configuration, never from code |
| Money | Snapshots add posted amounts and never round |
| Business date; EOD steps idempotent and restartable | R2, R6, R9, R11, R13 |
| Every action is audited | R18 |
| Staff see only their own branch | R16: HQ only |
| Platform operator never sees customer data | `/api/eod` is outside `/api/platform/**`, so their token is refused |
| Sensitive actions need maker-checker | R1, R11 |
| Customer data stays in Indonesia | Not affected. Failure codes, mismatches and logs carry only products, branches, GL accounts and totals |
| Sharia rules | Not touched: nothing is accrued, distributed or charged |
| Golden tests | No calculation beyond adding debits and credits, so no signed-off figure is needed |
| Screens in Bahasa Indonesia | R17 |

## Out of scope

- Accruals, kolektibilitas, PPAP, maturities and distributions.
- Requiring teller sessions to be closed first (ADR 0006). The teller module adds that check when it exists.
- A screen to start EOD and see its runs. Until there is one, HQ starts EOD through the API, and only the approval is on a screen.
- Starting EOD on a schedule, and telling anyone that a run failed.
- A holiday calendar.
- Real control accounts for a tenant. They come with its chart of accounts.
- Holding anything other than postings. Customers can still be registered while EOD runs.
- Reversals (#20). Until they and the products exist, a mismatch can arise only in tests.

## Dependencies

#19 and #16, which the intent names, and #5 are on `main`.

## Areas of concern

C1. **Which date comes next.** ADR 0006 says EOD opens the next business date, but not which one that is. There is no holiday calendar. A date that has been opened cannot be taken back.
- Option A (recommended): HQ gives the next date when asking for EOD, and the checker sees it before approving. It handles weekends, Saturday opening and long holidays such as Lebaran without a calendar. The limit of 14 days catches a wrong month or year.
- Option B: always the next Monday to Friday. Nobody can mistype it, but the system would open on public holidays, and a BPRS that works on Saturday could not.
- Option C: always the next calendar day. Somebody must then run EOD for every Saturday, Sunday and holiday.

Owner: product
Decision: Option A (2027-01-02).

C2. **How the audit log and journals name EOD.** Every record names a person today. The comment on the issue asks compliance to approve how work with no staff member is recorded.
- Option A (recommended): a separate kind of actor, `SYSTEM`, with the name of the process (`EOD`) and no branch. The Approval Request id on the record leads to the two people who started the run.
- Option B: name the checker who approved the run. Every record then has a person, but it says that they did things they did not do, such as expire a colleague's request.

Owner: compliance
Decision: Option A (2027-01-02).

C3. **Whether postings resume after a failed run.** The business date has not moved, and a mismatch can only be corrected by posting on that date.
- Option A (recommended): postings resume at once, on the same business date. Corrections are possible, and if EOD fails at night, branches can still open in the morning. Transactions made then carry the earlier date, and the second run includes them.
- Option B: postings stay held until HQ releases them. No customer transaction can land on a date whose closing had begun, but branches cannot serve customers until HQ acts.

Owner: accounting
Decision: Option A (2027-01-02).

C4. **Spring Batch's own tables have no tenant.** Criterion 1 asks for Spring Batch, whose bookkeeping tables are shared by every tenant and have no `tenant_id`. ADR 0008 requires one on every business table.
- Option A (recommended): treat them as technical tables, outside the rule. They hold only tenant ids, run ids, dates, step names and statuses. No endpoint reads them, error texts are reduced to the failure code before Batch stores them, and a test checks that.
- Option B: add `tenant_id` and row-level security to them. The rule then has no exception, but we would maintain our own version of Spring's tables and check it at every upgrade.

Owner: security
Decision: Option A (2027-01-02).
