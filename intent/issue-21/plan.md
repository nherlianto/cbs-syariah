# Plan: EOD foundation: business date, GL snapshots and the control-account check

From: intent.md and spec.md (issue #21). C1 to C4 are all decided as option A.

Backend paths are under `backend/src/main/java/id/cbs/syariah/` unless they start with `db/`, which is under `backend/src/main/resources/`. Frontend paths are under `frontend/src/`.

## Files that change

### Database

| File | Change |
|---|---|
| `db/migration/V13__eod.sql` (next free number) | `eod_run`, `gl_balance_snapshot`, `control_account`, the changes to existing tables below, and Spring Batch's tables in the schema `batch` |
| `db/dev/R__dev_seed_ledger.sql` | `control_account` rows: `TABUNGAN_WADIAH` 210.01, `TABUNGAN_MUDHARABAH` 220.01, `DEPOSITO_MUDHARABAH` 220.02, `MURABAHAH` 140.01 |

In the migration:

- **`eod_run`**: `tenant_id`, `id` (identity), `business_date`, `next_business_date`, `status` (`RUNNING`, `COMPLETED`, `FAILED`, `INTERRUPTED`), `started_at`, `ended_at`, `approval_request_id`, `failure_code`, `mismatches` (jsonb). Checks: the next date is 1 to 14 days later; an ended run has an end time; only a failed run has a failure code. Unique `(tenant_id) where status = 'RUNNING'` and `(tenant_id, business_date) where status = 'COMPLETED'`. The application may update only `status`, `ended_at`, `failure_code` and `mismatches`, and a trigger refuses any change to a run that is no longer `RUNNING`.
- **`gl_balance_snapshot`**: key `(tenant_id, business_date, gl_account_code, branch_code)`, `balance numeric(19,2)`, foreign key to `gl_account`. The application may select, insert and delete, not update. A trigger refuses an insert or delete for any date other than the tenant's current business date.
- **`control_account`**: key `(tenant_id, product)`, unique `(tenant_id, gl_account_code)`, foreign key to `gl_account`. Read only.
- **`business_date`**: revoke insert and delete from `cbs_app`.
- **`journal`**: add `posted_by_kind`, `STAFF` by default, or `SYSTEM`.
- **`audit_record`**: `actor_kind` also accepts `SYSTEM`. The existing check already demands that such a record has no branch.
- **`batch` schema**: the PostgreSQL script of Spring Batch 6.0.6, with its tables and sequences created in `batch`. `cbs_app` gets usage on the schema and its sequences, and select, insert, update and delete on its tables.

### Backend

| File | Change |
|---|---|
| `businessdate/` (new): `package-info.java`, `BusinessDates.java` and `internal/JooqBusinessDates.java` (both moved from `eod`), `ClosingDay.java`, `internal/JooqClosingDay.java` | `ClosingDay` reads the date with its `eod_running` flag, can lock that row, and holds, releases and advances it |
| `approval/ApprovalContext.java`, `audit/AuditLog.java`, `customer/CustomerContext.java`, `ledger/JournalInquiry.java`, `ledger/PostingService.java`, `staff/StaffDirectory.java` | Import `BusinessDates` from its new module |
| `security/SystemActor.java` (new) | An enum with one value, `EOD` |
| `security/TenantScope.java`, `ThreadTenant.java` | `callAsSystem(tenantId, actor, action)`, which refuses a thread with any login |
| `security/CurrentActor.java` (new) | Who acts on this thread: a staff member or a system actor; throws when there is neither |
| `audit/AuditableAction.java`, `JooqAuditRecords.java`, `AuditRecord.java` | `ActorKind.SYSTEM`, a factory `bySystem(...)`, and `actorKind` in the answer of `GET /api/audit` |
| `ledger/PostingService.java`, `JooqJournals.java`, `Ledger.java`, `PostingsHeldException.java` (new) | The check under the counter lock, and posting by the system actor |
| `ledger/JooqJournalQueries.java`, `JournalView.java` | `postedByKind` in the answer |
| `ledger/GlBalance.java`, `GlBalances.java`, `SubledgerTotals.java`, `BranchTotal.java`, `ControlAccountMismatch.java`, `DayClosing.java` (new, public), with their internal classes; `Side.java` becomes public | Balances as of now; the product interface; and for `eod`: wait for postings in progress, write the snapshot, compare |
| `approval/Approvals.java`, `ApprovalRequests.java`, `ApprovalExpiry.java`, `ApprovalContext.java`, `JooqApprovalRequests.java` | `expireOverdue(SystemActor)` |
| `eod/` : `EodController`, `EodErrorHandler`, `EodWebConfig` with an HQ check before binding, `EodRequests`, `EodRunHandler` (the approval handler), `EodRuns` (the table), `RunLock`, `EodLauncher`, `EodJobConfig`, `EodSteps`, `EodStepFailedException`, and view records | Everything else in the spec |
| `backend/build.gradle.kts` | `spring-boot-starter-batch-jdbc` |
| `application.yml` | `spring.batch.job.enabled: false`; `spring.batch.jdbc`: `initialize-schema: never`, `table-prefix: batch.BATCH_`, `isolation-level-for-create: read-committed` |

### Frontend

| File | Change |
|---|---|
| `approval/kinds.ts` | `EOD_RUN`: "Tutup hari (EOD)", with "Tanggal yang ditutup" and "Tanggal berikutnya" |
| `approval/ApprovalDetail.tsx` | The approval question says what happens: transactions are held, and the next date opens. It no longer assumes that a request is about somebody |
| `api/messages.ts` | Texts for `BUSINESS_DATE_CHANGED`, `EOD_ALREADY_RUNNING` and `POSTINGS_IN_PROGRESS` |

### Documents

ADR 0006, 0008, 0011 and 0013, and `CLAUDE.md`, as the spec lists. `CLAUDE.md` also loses its line saying that Batch is added later. `GLOSSARY.md`: Snapshot and System Actor.

## How the harder parts work

- **Starting** (R2 to R6). The handler, inside the approval's transaction: takes the `journal_counter` row, which waits for postings in progress; locks the `business_date` row; checks the dates again; marks an interrupted run as such; inserts the new run; takes its run lock; sets `eod_running`; and audits. After commit, the run and its lock are handed to a background thread. On rollback the lock is released.
- **`Ledger.post`** (R5, R6). Once it has the counter row, it reads the business date and `eod_running` again. Running and not the `EOD` actor: `PostingsHeldException`. A date other than the one the lines were built for: the same exception. The `EOD` actor when nothing is running: rejected. The exception marks the caller's transaction rollback-only, as other rejections do. A retry of a journal that is already posted still returns its number, because it posts nothing.
- **The run lock** (R13). A PostgreSQL advisory lock on the run's id, held by a connection of its own outside the pool, so that runs cannot use up the pool. The server drops it when the process dies. A run with status `RUNNING` whose lock nobody holds (read from `pg_locks`) is interrupted. The lock is taken before the run is committed, so there is no moment when a new run looks interrupted.
- **A replaced run does nothing more** (R13). Every step's transaction, and the one that records a failure, first locks the run's own row and stops unless it is still `RUNNING`.
- **Threads** (R4). One virtual thread per run, with no queue, so that no tenant waits for another. Inside `callAsSystem`, it starts the Batch job on the same thread.
- **Steps** (R7 to R9, R11). Three tasklets, each with one transaction of its own. Each job has the run id as its identifying parameter, so a second run is a new job and starts at the first step. The snapshot step deletes the date's rows and writes them again.
- **Errors** (R10, C4). A tasklet catches everything and throws `EodStepFailedException`, which has only a code: no cause, and no stack trace. To make that hold for a failing commit too, the step itself runs on a `ResourcelessTransactionManager` and the real transaction is inside the tasklet. The original error goes to the application log, as elsewhere. Codes: `CONTROL_ACCOUNT_MISMATCH` and `STEP_FAILED`.
- **The balance** (R7, R14). One query serves both: the latest snapshot date before the business date, its rows, plus the lines of journals after it. A snapshot left by a failed run has the current date, so it is never the starting point.
- **The comparison** (R8). The products are those in `control_account` together with those of the `SubledgerTotals` beans, and the branches are those on either side. Two beans for one product stop the application from starting.
- **The advance** (R9). The sweep runs after the date has moved, in the same transaction, so expiry uses the new date. It skips requests that are locked.

## Built differently

- There is no `CurrentActor`. `SystemActor.find()` answers the one question the callers had, and the method on `TenantScope` is `runAsSystem`, with no result to return.
- The sweep is an interface of its own, `ApprovalSweep`, and not a method of `Approvals`: the approval handlers are beans that `Approvals` needs, and EOD's handler would have needed `Approvals` back. For the same reason the checks before a start are in `EodStartCheck`.
- A start that waits ten seconds for a run which looks dead but is still working answers `EOD_ALREADY_RUNNING`.
- The code was written in fewer, larger commits than the steps below, with most tests after the code they cover.
- The database also refuses to move a business date back, because that would reopen a closed date's snapshot (R15). Two customer tests arranged an earlier date with an update; they now replace the row, with the same assertions.
- The audit log refuses a record in the name of a System Actor from a thread that does not act as it.
- R13 is proven in parts, not in one sequence: the lock of a working run is cut, and a replacement is refused while a step is at work; a run left by a dead process is replaced; and a replaced run that wakes up changes nothing. A working run whose lock connection breaks does show as interrupted, as listed under Risks.
- If recording a failure fails too, as in a database outage, the run stays `RUNNING` without a lock. It shows as interrupted, and HQ runs the date again.
- `BusinessDatesTests` lost the test that a tenant's inserted row belongs to it, because the application can no longer insert one. A test that it cannot takes its place.
- The synthetic test subledger is `EodTest.Wadiah`, and `PostingsHeldIntegrationTests` is in `eod`, because it starts real runs.

## Order of work

Write each step's tests first and see them fail. Each step is one commit that builds and passes its own tests.

1. **Move the business date** to `businessdate`, with no change in behaviour. Only imports and packages change in tests.
2. **The system actor** in `security`, `audit` and `ledger`, with its two columns (R18, R19, R21).
3. **Balances, snapshots and control accounts** in `ledger` (R7, R8, R14, R15).
4. **Holding postings** (R5, R6).
5. **Sweep** of overdue requests (R9).
6. **Spring Batch**, with its schema and settings, and a test job that fails on purpose, to prove what Batch stores (C4).
7. **Runs**: request, approval, steps, failure, interruption, audit (R1 to R4, R9 to R13, R18).
8. **Viewing** (R16).
9. **Inbox** (R17).
10. **Scenarios** across dates (R22), then the documents.

The migration grows with steps 2 to 7 and is one file in the end, because it has not been released in between.

Then `./gradlew build`, `npm test`, `npm run lint` and `npm run build`, and one EOD in the running application: ask through the API, approve in the inbox in Chromium, and see the new date. Last, spec-reviewer, security-reviewer and test-reviewer on the whole change. security-reviewer must PASS.

### Existing tests that change

- `BusinessDatesTests` writes its rows as the application, which may no longer insert or delete. It arranges them as the owner instead. Two assertions become stricter: tenant B's delete, and its insert for tenant A, are refused for lack of permission.
- `TenancyTests` gains the three new tables. Its check that every table is tenant-scoped gets one exception, the schema `batch`, with the exact list of tables expected there.
- `AuditLogIntegrationTests`, `JournalApiIntegrationTests`: the new field in the answer, if they compare whole objects.
- `LedgerTestData.reset` also clears the new tables.

No other assertion changes. A failing one means the code is wrong.

## Risks

- **Step 4 is the riskiest.** It changes the one path that every money movement takes. A mistake either posts on a closed date or blocks a bank. The tests use real concurrent transactions, stopped on either side of the lock, and the existing ledger tests must pass unchanged.
- **Deadlock.** Approving takes the approval row, then the counter, then the business date. `Ledger.post` takes the counter and only reads the date. No code may lock `business_date` and then post; the Javadoc says so.
- **A long transaction delays the start.** The approval waits until postings in progress have committed. It gives up after 10 seconds with `POSTINGS_IN_PROGRESS` (409). The request stays Pending, and can be approved again.
- **Connections.** Each active run uses one extra database connection. With very many tenants closing at once, `max_connections` has to be raised.
- **The run lock's connection may break while the run works.** The run then looks interrupted and may be replaced. It can still change nothing afterwards, so the result stays right.
- **Batch's transaction setup** (see Errors) is the least certain part, so step 6 proves it before anything depends on it.
- **Corrections need reversals (#20).** Until then a mismatch can be corrected only by a new posting.
- **Alternatives not taken.** Batch's own restart: it would skip the finished snapshot, although postings were made since. Snapshot, comparison and advance in one transaction: simpler, but it leaves no place for the products' long steps. A heartbeat instead of a lock: a slow run could be taken for a dead one.

## Proof

Backend tests are in `backend/src/test/java/id/cbs/syariah/`, in the package of the module. They run against the real database as `cbs_app`.

| Requirement | Test that proves it |
|---|---|
| R1 | `EodApiIntegrationTests`: 202 and nothing started; every other role 403, before validation; the maker cannot approve |
| R2 | `EodApiIntegrationTests`: an old or future closing date 409; 0 and 15 days 400, 1 and 14 accepted; 409 while running; the date moved between request and approval |
| R3 | `EodRunIntegrationTests`: approval, run and hold commit together; a failure in the handler leaves all three undone and the lock free |
| R4 | `EodRunIntegrationTests`: two starts at once give one run; tenant B completes while tenant A's run is stopped in a step |
| R5 | `PostingsHeldIntegrationTests`: refused with nothing left behind, even when the caller catches it; tenant B posts; the `EOD` actor posts on the closing date, and not when nothing runs |
| R6 | `PostingsHeldIntegrationTests`: a posting in progress finishes before the start; one waiting for the counter is refused; one that read the date before a whole run is refused |
| R7 | `GlBalancesIntegrationTests`: several accounts and branches, a balance back at zero, RAK, a second day built on the first |
| R8 | `ControlAccountIntegrationTests`: equal; different in one branch only; control account with no subledger, and the reverse; all mismatches reported; wrong side; two beans for one product |
| R9 | `EodRunIntegrationTests`: date, status, release and expiry commit together; a failing sweep leaves the date. `ApprovalIntegrationTests`: the last decision date itself does not expire; a locked request is left |
| R10 | `EodRunIntegrationTests`: date unchanged, code and mismatches stored, postings accepted again |
| R11 | `EodScenarioTests`: failed run, more postings, second run; the result equals that of a tenant whose first run succeeded |
| R12 | `EodApiIntegrationTests`: 409 for a closed date, and no row changes |
| R13 | `EodRunIntegrationTests`: the lock's connection is cut: shown as interrupted, postings held, a new run completes; a working run is refused a replacement; the replaced run resumes and changes nothing |
| R14 | `GlBalancesIntegrationTests`: first day, after one closing, and after a failed run that left a snapshot |
| R15 | `GlBalancesIntegrationTests`: insert, update and delete for a closed date are refused by the database |
| R16 | `EodApiIntegrationTests`: content, order, paging, and 403 for other roles and the Platform Operator |
| R17 | `approval/ApprovalsPage.test.tsx`: label and both dates in Indonesian; approve; the three new error codes |
| R18 | `EodRunIntegrationTests`: every audit record with its actor and request id. `AuditableActionTests`: a system action has no branch |
| R19 | `LedgerPostingIntegrationTests`: kind stored for both; neither throws. The migration leaves existing journals as `STAFF` |
| R20 | `EodTenantTests`: tenant B reads and writes none of A's rows, and sees none of A's runs; no tenant throws in each new API. `TenancyTests` for the tables |
| R21 | `SystemAccessTests` (ArchUnit): who may use `TenantScope`, `SystemActor` and `ClosingDay` |
| R22 | `EodScenarioTests`: four business dates over a weekend, with a mismatch and its correction, an interruption, and tenant B posting throughout. `SnapshotProperties` (jqwik): each snapshot equals the sum of all lines up to its date |
| C1 | R2's tests |
| C2 | R18's tests |
| C3 | R10's and R11's tests |
| C4 | `BatchTablesTests`: after a step fails with an amount and a name in its message, neither is in any column of any `batch` table; nothing starts at startup; `TenancyTests` lists the schema's tables |
| Module boundaries | `ModularityTests` |
