# Spec: Maker-checker approval

From: intent.md (issue #5).

Terms used below, beyond `GLOSSARY.md`:

- **Kind**: what an Approval Request asks for, such as `STAFF_MEMBER_CREATE`. One module owns each kind.
- **Subject**: the record a request is about. For the staff kinds it is a Staff Member, identified by username, because a new one has no id yet.
- **Handler**: the code an owning module registers for a kind. It decides who may check the kind, and applies the change.

## Requirements

**Making a request**

- **R1.** `POST /api/users` and `PUT /api/users/{id}` change neither the directory nor Keycloak. They return 202 with the Approval Request id. (Criterion 1)
- **R2.** What those endpoints refuse today, they still refuse before any request is made: a non-HQ caller (403), an invalid field, an unknown branch or a changed username (400), an unknown Staff Member (404), and a username or email already in the directory (409). (Criterion 1)
- **R3.** An Approval Request holds its tenant, kind, subject, maker, before and after values, status, and the time it was made. Once decided, it also holds who decided it, when, and the reason if it was rejected. Before is empty for a create. (Criterion 2)
- **R4.** A subject has at most one Pending request, and a second gets 409. This holds when two are made at the same time. A Pending request that is past its expiry does not count: it is expired first. (Criteria 6, 8)

**Listing**

- **R5.** `GET /api/approvals` lists, newest first and paged, the requests the caller may check and those the caller made, whatever their status, with before and after values. It can be filtered by status. For the staff kinds, HQ sees all of the tenant's requests except one about themselves that someone else made. Staff with nothing to see get an empty list. (Criterion 3)

**Deciding**

- **R6.** Approving applies the change through the owning module's handler. The change, the Approved status and the audit records commit together or not at all. (Criteria 1, 4)
- **R7.** The maker, and the Staff Member the request is about, get 403 when they approve or reject. So does anyone the handler does not accept. For the staff kinds, the handler accepts HQ of the same tenant. (Criterion 4)
- **R8.** Rejecting needs a reason that is not blank (400 without one). Only someone who may approve a request may reject it. (Criterion 5)
- **R9.** Only the maker may withdraw a request. Anyone else gets 403. (Criterion 5)
- **R10.** Only a Pending request can be approved, rejected or withdrawn. Any other status gets 409. When two decisions on one request arrive together, one succeeds and the other gets 409. (Criteria 5, 6)
- **R11.** Approving gets 409, and the request stays Pending, when the subject's current state differs from "before", or when the change is no longer valid, for example because the username or email has been taken since. (Criterion 6)
- **R12.** If Keycloak fails during an approval, the answer is 502, nothing is applied, and the request stays Pending. The request shows when the last attempt failed and a fixed error code, never Keycloak's own message. Approving again applies the change once. (Criterion 7)

**Expiry**

- **R13.** A request can be decided up to and including the fifth business day after the business date it was made on. After that it is Expired. Business days are Monday to Friday; public holidays count (C3). The last day is fixed when the request is made, so a later change of the setting does not move it. (Criterion 8)
- **R14.** The number of days is a setting of each tenant, and 5 when the tenant has none. The application can read it but not change it. (Criterion 8)
- **R15.** Expiry is checked when a request is listed, acted on, or stands in the way of a new one (R4). Acting on an expired request gets 409, and the Expired status is kept even though the action was refused. (Criterion 8)

**Audit**

- **R16.** Making, approving, rejecting, withdrawing and expiring a request are each audited with the Approval Request id. A failed approval attempt (R12) and each listing are audited too. (Criterion 9)
- **R17.** The change itself keeps its own audit record, such as `STAFF_MEMBER_UPDATED`. It names the checker, whose action applied it, and carries the Approval Request id, which leads to the maker. (Criterion 9)

**Protection in the database**

- **R18.** The application cannot delete a request, change its kind, subject, maker or values, or change anything once it is decided. The database refuses these, and refuses a request approved or rejected by its own maker. (Criteria 2, 4)
- **R19.** Tenant B can neither see nor act on tenant A's requests: B gets 404, as for an id that does not exist. Both tenants can have a Pending request for the same subject name. With no tenant, the module throws `IllegalStateException`. (Criteria 2, 10)

**Tests**

- **R20.** Each requirement has a test that fails without it, including the cross-tenant cases, simultaneous decisions, and a Keycloak failure followed by a successful retry. (Criterion 10)

## Design

### `approval` module

It depends on `audit`, `eod`, `security` and `shared`, and never on a module that owns a kind. Owning modules depend on it.

| Public API | Purpose |
|---|---|
| `Approvals.request(...)` | Takes a kind, a subject, the username of the Staff Member it is about (if any), before and after values, and the maker. Returns the id. It runs in the caller's transaction. |
| `ApprovalHandler` | Implemented by owning modules, one per kind: whether a staff member may check the kind, and applying an approved request. |
| `ApprovalRequest` | What a handler receives. |

The rules for the maker, the subject, the reason, the single Pending request, expiry and audit live in this module, so a handler cannot loosen them. A handler can add its own, such as #20's ACCOUNTING or HQ checkers. Two handlers for one kind stop the application from starting.

Before and after are stored as JSON, under the same rule as audit values: never a secret. New Staff Members set their password through Keycloak's email, so no password reaches a request.

### Order of an approval

1. Lock the request's row. Not found in this tenant: 404.
2. Check the caller (R7), then the status (R10), then expiry (R15).
3. Mark it Approved and write its audit record.
4. Call the handler. It locks the subject, compares it with "before", changes it, and calls Keycloak last (ADR 0012).
5. Commit. If the commit fails, the existing undo in `staff` reverses the Keycloak change.

If step 4 fails, everything rolls back. For a Keycloak failure, a second transaction then records the error and the failed attempt.

### `staff` module

Two kinds, `STAFF_MEMBER_CREATE` and `STAFF_MEMBER_UPDATE`. `StaffDirectory.create` and `update` split into a check that runs when the request is made, and an apply step that repeats the check when it is approved. The Platform Operator's creation of a tenant's first two HQ Staff Members stays without approval (ADR 0012).

An update that changes nothing still makes a request. Approving it writes the directory's values to Keycloak again.

### Tables

One migration, the next free version (V10 today). Both tables have `tenant_id` first in their keys and forced row-level security.

| Table | Key | Holds | Application role may |
|---|---|---|---|
| `approval_request` | id | the fields in R3, the business date it was made on, the last day it can be decided, the last error and its time | read, insert, update of the status, decision and error columns only |
| `approval_setting` | tenant only | number of business days before expiry | read |

A partial unique index allows one Pending request per subject. A trigger refuses changes to a decided request, and a check constraint refuses a checker who is the maker.

### Endpoints

| Request | Result |
|---|---|
| `POST /api/users`, `PUT /api/users/{id}` | 202 with `approvalRequestId` |
| `GET /api/approvals?status&page&size` | A page of requests. `size` is 20 by default and 100 at most. |
| `POST /api/approvals/{id}/approve` | 200 with the request; 403, 404, 409 or 502 |
| `POST /api/approvals/{id}/reject` with `reason` | 200 with the request; 400, 403, 404 or 409 |
| `POST /api/approvals/{id}/withdraw` | 200 with the request; 403, 404 or 409 |

`/api/approvals` is open to every staff role, because later kinds have other makers and checkers. Errors are problem details, as elsewhere. The change to `/api/users` breaks no screen: the back office does not call it yet.

### Audit actions

`APPROVAL_REQUEST_MADE`, `_APPROVED`, `_REJECTED`, `_WITHDRAWN`, `_EXPIRED`, `_APPROVAL_FAILED` and `_LISTED`. A refused attempt (403 or 409) is not audited, which is how the staff API works today.

### Decision records

The build stage amends **ADR 0011** with the one-Pending-request rule for every kind, who the applied change names (R17), and the decisions below. It adds `approval` to the module list in **`CLAUDE.md`**.

## How each constraint is met

| Constraint | Met by |
|---|---|
| Every row has a tenant | The tables above; R19 |
| Every transaction is tenant-scoped | The tenant comes from the caller's token. No endpoint takes one |
| No tenant is an error | R19 |
| Configuration is per tenant | R14 |
| Isolation is tested | R19, R20 |
| Business date | R13 counts from `BusinessDates`. Wall-clock times are only recorded |
| Sensitive actions need maker-checker | This change builds it, and applies it to Staff Members. The others follow in their own issues |
| Every action is audited | R16, R17 |
| Staff see only their own branch | The staff kinds are seen only by HQ and the maker. A later kind's handler must apply the branch rule |
| Platform operator never sees customer data | `/api/approvals` is outside `/api/platform/**`, so their token is refused |
| Customer data stays in Indonesia | Not affected. Values go to the database only, never to logs or error messages |
| Ledger invariants, sharia rules, golden tests | Not touched: no money moves and nothing is calculated |

## Out of scope

- Kinds owned by other modules, and the other staff actions: deactivation (#3), roles (#4), reversals (#20), templates (#22).
- The EOD sweep (#21). Until #21 moves the business date, no request expires in practice. Tests move the date themselves.
- Back-office screens. Requests are made and checked through the API only, and no issue covers the screens yet.
- Telling a checker that a request is waiting.
- A way to change the expiry setting. It is a parameter, so it needs its own kind.

## Dependencies

#12, which the intent names, is on `main`.

## Areas of concern

C1. **A request about oneself.** Criterion 4 stops a Staff Member from *checking* a request about themselves, but does not say whether they may *make* one. It matters in a tenant with only two HQ staff, which is how every tenant starts. If one of them makes a request about the other, nobody is left to check it.
- Option A (recommended): allow it for name, email and branch. The other HQ Staff Member still has to approve. Role changes stay barred, as #4 requires.
- Option B: refuse it. In a tenant with two HQ staff, neither one's details could then be changed until a third is added.

Owner: security
Decision: Option A (2027-01-01).

C2. **Who the audit log names when a request expires.** Criterion 9 wants expiry audited, and every audit record names a person. Nobody decides an expiry: it is noticed when someone lists or acts on requests.
- Option A (recommended): name the staff member whose action brought it to light, and mark the record as an automatic expiry. #21 adds a system actor, already planned for journals, and its sweep uses that.
- Option B: add the system actor to the audit log now. This decides part of #21 early, before compliance has approved how a system actor is recorded.

Owner: compliance
Decision: Option A (2027-01-01).

C3. **What counts as a business day.** The system has no holiday calendar and keeps no list of past business dates, only the current one.
- Option A (recommended): count Monday to Friday and ignore public holidays. Around a holiday, a checker has fewer working days than five.
- Option B: count calendar days. It is simpler, but a request made before a long holiday such as Lebaran could expire before anyone returns.
- Option C: add a holiday calendar for each tenant first. It is the most exact, but it is a new feature that someone has to maintain every year.

Owner: product
Decision: Option A (2027-01-01).
