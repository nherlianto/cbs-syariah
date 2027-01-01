# Plan: Maker-checker approval

From: intent.md and spec.md (issue #5). C1 to C3 are all decided as option A.

Main paths are under `backend/src/main/java/id/cbs/syariah/`, test paths under `backend/src/test/java/id/cbs/syariah/`. There is no new dependency and no frontend change.

## Files that change

### `approval` module (new)

All in the package `approval`. It uses `audit`, `eod` and `security`, and no module that owns a kind.

| Public type | What it is |
|---|---|
| `Approvals` | Interface with `long request(NewApprovalRequest request, StaffUser maker)`. Runs in the caller's transaction and fails without one |
| `NewApprovalRequest` | Record: kind, subject type, subject id, the username of the Staff Member it is about (or null), before (or null), after |
| `ApprovalHandler` | Interface, one Spring bean per kind: `String kind()`, `boolean mayCheck(StaffUser staff)`, `void apply(ApprovalRequest request, StaffUser checker)` |
| `ApprovalRequest` | Record a handler receives: id, kind, subject, maker, before, after |
| `PendingApprovalExistsException` | The subject already has a Pending request. The owning module answers 409 |
| `ApprovalConflictException` | Thrown by a handler when the change can no longer be applied (409) |
| `ApprovalUnavailableException` | Thrown by a handler when another system failed (502). Carries a fixed error code, never that system's message |

`mayCheck` takes no request, because the list must filter by kind in SQL. A later kind whose checkers depend on the branch will have to extend it, and its Javadoc says so.

| Internal type | What it does |
|---|---|
| `ApprovalRequests` | Implements `Approvals` |
| `ApprovalDecisions` | List, approve, reject and withdraw |
| `ApprovalHandlers` | Finds the handler of a kind. Two handlers for one kind, or a request of a kind with none, is an error |
| `ApprovalContext` | The tenant check, the dates and the audit events that the others share |
| `ApprovalExpiry` | Works out a request's last day, and marks overdue requests Expired with their audit record |
| `BusinessDays` | Pure: adds N Monday-to-Friday days to a date |
| `JooqApprovalRequests` | All SQL on the two tables |
| `ApprovalController`, `ApprovalErrorHandler` | The endpoints and their problem details |
| `StoredRequest`, `ApprovalStatus`, `ApprovalView`, `ApprovalPage`, and exceptions for not found, not allowed and already decided | Values, responses and refusals |
| `package-info.java` | Describes the public API |

Every entry point calls `CurrentTenant.require()` first and checks that the staff member belongs to that tenant, as `StaffDirectory` does.

**Making.** Find the subject's Pending request and lock it. If it is overdue, expire it; otherwise throw `PendingApprovalExistsException`. Insert the new request with its last day, and audit it. If two arrive together, the unique index stops the second, which becomes the same exception.

**Approving.** `ApprovalDecisions.approve` is not itself transactional. It runs the steps in the spec in one `TransactionTemplate` call:

1. Lock the row, or 404. Check the maker, the subject and `mayCheck` (403), then the status (409).
2. If it is overdue, mark it Expired, audit that, and *return* an outcome. The controller turns it into 409 after the commit, so the Expired status is kept.
3. Mark it Approved, audit it, then call the handler last.

An exception rolls all of it back. For `ApprovalUnavailableException`, a second transaction then stores the error code and time, only if the request is still Pending, and audits `APPROVAL_REQUEST_APPROVAL_FAILED`. Rejecting and withdrawing use the same checks and the same outcome for an overdue request.

**Listing** expires overdue requests that the caller can see, then reads the page, then audits the listing. It skips rows locked by a decision in progress rather than wait for Keycloak. The visibility rule is one SQL condition used by both steps: the caller is the maker, or the kind is one they may check and the request is not about them.

An expiry record names the caller, with `"automatic": true` in its after values (C2).

### `staff` module

| File | Change |
|---|---|
| `StaffChangeRequests.java` (new) | Checks a create or update as `StaffDirectory` does today, then calls `Approvals.request`. The subject is the username with its tenant prefix |
| `StaffMemberCreateHandler.java`, `StaffMemberUpdateHandler.java`, and their base `StaffApprovalHandler.java` (new) | The two kinds. `mayCheck` is the HQ role. The base translates exceptions as below |
| `StaffValues.java` (new) | Turns directory values into the maps that requests and audit records hold, and back |
| `StaffMemberChangedException.java` (new) | The entry is no longer what it was when the change was asked for |
| `StaffDirectory.java` | `create` and `update` become the apply step: they take the Approval Request id and put it in the audit record. `update` also takes the expected current entry, locks the row and compares. The checks move into `checkCreate` and `checkUpdate`, which `StaffChangeRequests` calls |
| `StaffMemberRepository.java`, `JooqStaffMemberRepository.java` | Find by id with a row lock |
| `StaffController.java` | `POST` and `PUT` call `StaffChangeRequests` and return 202 with `approvalRequestId` |
| `StaffErrorHandler.java` | `PendingApprovalExistsException` gives 409 |

| From the apply step | Becomes |
|---|---|
| The entry differs from "before", is gone, or a username or email is taken, including by the database's unique keys | `ApprovalConflictException` |
| Keycloak refuses a value, or has no such user in the tenant | `ApprovalConflictException` |
| `StaffAccountsUnavailableException` | `ApprovalUnavailableException` with the code `KEYCLOAK_UNAVAILABLE` |

`HqStaffOnboarding` and `createFirstHqStaff` keep their behaviour.

### Database

`backend/src/main/resources/db/migration/V<next>__approval.sql` (V10 today) creates the two tables in the spec, with forced row-level security. Beyond what the spec says:

- `approval_request` also stores the maker's branch and the username it is about. `reason` is at most 500 characters.
- Check constraints: a reason exactly when Rejected; a decision time exactly when not Pending; Approved and Rejected need a checker who is neither the maker nor the Staff Member it is about; Withdrawn is by the maker.
- A unique index on tenant, subject type and subject id, where the status is Pending.
- A trigger, for every role: a new row must be Pending, a decided row cannot change, and the kind, subject, maker, values and dates never change.
- Grants: revoke `UPDATE`, `DELETE` and `TRUNCATE`, then grant `UPDATE` on the status, decision and error columns only. `approval_setting` is read-only.

`approval_setting.expiry_business_days` is from 1 to 60. A tenant with no row gets 5.

### Documents

- `docs/adr/0011-one-approval-module-for-maker-checker.md`: one Pending request per subject for every kind; the change is audited under the checker; how a failed approval is retried; the decisions on C1 to C3.
- `CLAUDE.md`: `approval` joins the module list.

### Tests

| File | Change |
|---|---|
| `approval/BusinessDaysTests.java` (new) | Unit tests: each weekday as a start, weekends, month and year ends |
| `approval/ApprovalRequestTableTests.java` (new) | The database's own rules, as direct SQL under the application role and the owner |
| `approval/ApprovalIntegrationTests.java` (new) | The module's rules through a test-only kind with a handler that can be told to fail, so they are proved apart from `staff` |
| `staff/StaffApprovalIntegrationTests.java` (new) | The staff kinds end to end through the API, with Keycloak in memory |
| `staff/StaffApiIntegrationTests.java`, `staff/KeycloakWriteThroughTests.java`, `staff/KeycloakUnreachableTests.java`, `audit/AuditLogIntegrationTests.java` | They expect `POST` and `PUT` to apply at once, which criterion 1 changes. A helper makes the request and approves it as a second HQ Staff Member. What they assert about the result stays |
| `staff/StaffDirectoryTests.java`, `staff/StaffDirectoryTenantTests.java` | The new parameters |
| `TenancyTests.java`, `ApplicationStartupTests.java` | The two tables join the lists |

An existing assertion changes only where it checks the old immediate answer: 201 or 200 becomes 202, and a Keycloak failure moves from the create to the approval.

## Order of work

Write each step's tests first and see them fail. Each step is one commit and ends with its own tests and the module and tenancy tests passing. `./gradlew build` runs once, after the last step.

1. **The migration** (R3, R4, R18, R19), with `ApprovalRequestTableTests`, `TenancyTests` and `ApplicationStartupTests`.
2. **Making and expiry** (R3, R4, R13, R14, R16, R19), with `BusinessDaysTests`.
3. **Deciding and listing** (R5 to R12, R15, R16, R19), with the test-only kind.
4. **The staff kinds** (R1, R2, R5 to R7, R11, R12, R17). The endpoints switch to 202 here, and the existing staff tests change in the same commit.
5. **ADR 0011 and `CLAUDE.md`.**

Then run spec-reviewer, security-reviewer and test-reviewer on the whole change. security-reviewer must PASS.

## Risks

- **Step 4 is the riskiest.** It changes how every staff change works, and edits many existing tests. Reviewers should check that no assertion got weaker.
- **Keycloak is called while the request and the staff row are locked.** A slow Keycloak (15 seconds at most per call) makes a second decision on the same request wait. Other requests are not affected.
- **Losing the database connection during the commit.** The existing undo runs only when the database reports a rollback. If the outcome is unknown, it does not run, which narrows what step 5 of the spec's approval order says. The request then shows Pending or Approved, whichever the database kept. If Pending, approving again is still safe: an update sets the same state, and a create replaces the unused Keycloak user. If the new Staff Member has already set a password, the create gets 409 and bank IT must remove that user, as ADR 0012 already accepts.
- **Nobody can approve through a screen yet.** Once this is merged, staff changes in a running system need two API calls by two people.

## Proof

| Requirement | Test that proves it |
|---|---|
| R1 | `StaffApprovalIntegrationTests`: after a create or update, 202 and an id, and nothing changed in the directory or Keycloak |
| R2 | `StaffApiIntegrationTests`: the existing 400, 403, 404 and 409 cases, each leaving no request behind |
| R3 | `ApprovalIntegrationTests`: the recorded fields after making and after each decision |
| R4 | `ApprovalIntegrationTests`: a second request gets 409, also when two are made at once; an overdue one is expired and replaced |
| R5 | `ApprovalIntegrationTests` and `StaffApprovalIntegrationTests`: what the maker, another HQ, the subject and a teller each see; the status filter, order and paging |
| R6 | `ApprovalIntegrationTests`: a handler that writes and then fails leaves no change, no Approved status and no Approved record. `KeycloakWriteThroughTests`: an approval reaches the real Keycloak |
| R7 | `StaffApprovalIntegrationTests`: 403 for the maker, the subject and a non-HQ caller, on approve and on reject |
| R8 | `ApprovalIntegrationTests`: a missing, blank or too long reason gives 400; a rejection stores the reason and applies nothing |
| R9 | `ApprovalIntegrationTests`: the maker withdraws; a checker gets 403 |
| R10 | `ApprovalIntegrationTests`: every action on each decided status gives 409; of two approvals at once, one applies and one gets 409 |
| R11 | `StaffApprovalIntegrationTests`: the entry changed since, and the username or email taken since, give 409 and stay Pending |
| R12 | `KeycloakUnreachableTests`: 502, still Pending, the error code stored and no Keycloak message. `StaffApprovalIntegrationTests`: approving again then applies the change once |
| R13 | `BusinessDaysTests`. `ApprovalIntegrationTests`: decided on the last day, Expired on the next, and unmoved by a later change of the setting |
| R14 | `ApprovalIntegrationTests`: a tenant's own setting, and the default. `ApprovalRequestTableTests`: the application cannot change it |
| R15 | `ApprovalIntegrationTests`: listing, approving, rejecting and withdrawing an overdue request each leave it Expired, and the last three answer 409 |
| R16 | `ApprovalIntegrationTests`: one audit record with the request id for each action, including an expiry and a failed approval, and one for a listing |
| R17 | `StaffApprovalIntegrationTests`: the staff record names the checker and carries the request id |
| R18 | `ApprovalRequestTableTests`: delete, a change of values, a change after the decision, and a maker as checker are all refused |
| R19 | `ApprovalIntegrationTests`: tenant B gets 404 on A's request and does not see it listed; both can have a Pending request for one subject; no tenant throws `IllegalStateException`. `TenancyTests` for the two tables |
| R20 | The tests above |

No golden, jqwik or EOD scenario test is needed: no money moves and nothing is calculated. Expiry across several business dates is tested by moving the date. The EOD sweep comes with #21.

## Changes made while building

- Steps 2 and 3 are one commit, because the list and the decisions share the repository and the tests' two kinds.
- `ApplicationStartupTests` needed no edit: it reads its table list from `TenancyTests`.
- A Keycloak user missing from the tenant gives 409 on approval, where the old `PUT` gave 404, so that assertion in `KeycloakWriteThroughTests` changed too.
- A reject reason may not contain control characters, line breaks included, as for names in the directory.
- `StaffMember` gains `with(changes)`, and `CLAUDE.md` gains a paragraph on using the module, beyond the module list.
