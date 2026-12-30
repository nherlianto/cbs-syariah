# Spec: Tenant scope for work outside a staff request

From: intent.md (issue #16).

Terms used below:

- **No-login work**: code on a thread with no authenticated caller, such as an EOD step, a scheduled job, or an event listener on another thread.
- **Transaction's tenant**: the value of `app.tenant_id` in the current database transaction, which row-level security uses.

## Requirements

**Running work as a tenant**

- **R1.** No-login work can run an action as a named tenant. Every transaction that begins inside the action has that tenant as its `app.tenant_id`, so it reads and writes that tenant's rows only. (Criterion 1)
- **R2.** The scope ends when the action returns or throws. The next work on the same thread, including a pooled thread, does not inherit it. Work the action hands to another thread does not inherit it either. (Criteria 1, 6)
- **R3.** The scope refuses a tenant id that is null or malformed (`IllegalArgumentException`). It refuses to start inside a transaction or inside another scope (`IllegalStateException`). (Criterion 1)
- **R4.** The scope admits only a thread with no authentication, or a staff member of the same tenant. A Platform Operator, an anonymous web request, and any other authentication get `AccessDeniedException`. (Criteria 1, 5)

**Conflicts**

- **R5.** If the staff member and the explicit tenant differ, `IllegalStateException` is thrown and nothing runs in either tenant. This is checked when the scope is entered, and again whenever a transaction begins, because the staff member can change inside the scope. If they are the same, the work runs. (Criterion 2)

**Failing when there is no tenant**

- **R6.** `Branches.exists()` throws `IllegalStateException` when the transaction has no tenant, whatever code it is given, `null` included. With a tenant it answers as it does today. (Criterion 3)
- **R7.** Every `StaffDirectory` operation (`create`, `createFirstHqStaff`, `find`, `list`, `update`) throws `IllegalStateException` when the transaction has no tenant. It does so before it validates input, reads a row, publishes an audit event or calls Keycloak. (Criterion 3)
- **R8.** Every `StaffDirectory` operation given an acting staff member throws `IllegalStateException` when that person's tenant is not the transaction's tenant, at the same early point as R7. `createFirstHqStaff`, whose actor is a Platform Operator with no tenant, checks the tenant it was asked to onboard instead. (Criterion 4)

**Unchanged behaviour**

- **R9.** Outside onboarding, a Platform Operator's transactions still begin, have no tenant and see no tenant rows. Onboarding through `PlatformTenantScope` works as before. (Criterion 5)
- **R10.** Staff requests behave as before: same responses, same audit records. (Criterion 5, by extension)

**Tests**

- **R11.** Each requirement above has a test that fails without the change. Against the real database, they include: (Criterion 6)
  - On another thread with no tenant set, a transaction that calls `Branches`, and one that calls `StaffDirectory`, fails with `IllegalStateException`, even when the thread that started the work had a tenant.
  - On another thread inside a scope, the same calls see that tenant's data.
  - Work scoped to tenant B can neither read nor write tenant A's rows.
  - Two scopes run one after the other on one pooled thread each see only their own tenant, including when the first one throws.

## Design

### `security` module: two additions to its public API

**`TenantScope`**, a bean with `callInTenant(tenantId, action)`, which returns the action's result, and `runInTenant(tenantId, action)`. It applies R1 to R5. An EOD step would wrap its work in it, and the transactions begin inside.

**`CurrentTenant`**, a bean with one method, `require()`. It returns the transaction's tenant and throws `IllegalStateException` in these cases:

| Case | Why it throws |
|---|---|
| No transaction is active | A forgotten `@Transactional` would otherwise see zero rows |
| The transaction has no tenant | R6, R7 |
| The thread's staff member or scope names another tenant | The caller joined a transaction begun for someone else, which the check at transaction begin cannot see |

`require()` asks the database for the tenant (`current_tenant_id()`, from V4) on the transaction's own connection. It therefore reports what row-level security is enforcing, not what the thread believes. The cost is one small query per call, which is acceptable at the load in ADR 0008.

### `security` module: internal changes

- **One holder for the explicit tenant.** `TenantScope` and `PlatformTenantScope` share it, so neither can nest inside the other. `PlatformTenantScope` keeps its API and its rule that only a Platform Operator may enter. The two stay separate because they admit opposite callers.
- **The transaction manager resolves the tenant before it takes a connection.** The order matters: an exception thrown later, while the connection is being prepared, reaches the caller as Spring's `CannotCreateTransactionException`.

| Staff member | Explicit tenant | Transaction |
|---|---|---|
| none | none | begins with no tenant, sees no tenant rows (see C2) |
| A | none | tenant A |
| none | A | tenant A |
| A | A | tenant A |
| A | B | `IllegalStateException`; today it silently picks A |

### `branch` module

`JooqBranches.exists()` calls `CurrentTenant.require()` first. The Javadoc of `Branches` changes from "never true without a tenant" to the exception.

### `staff` module

`StaffDirectory` takes `CurrentTenant` as a collaborator and starts each operation with the check in R7 and R8. The exception is not mapped to a client error: it means a programming mistake, so a request that hit it would get a 500 with no detail. No normal request can reach it, because the actor and the transaction's tenant come from the same token.

### `eod` module

`BusinessDates.today()` already throws. `BusinessDates.find()` is concern C3.

### Rules for later work

- **Event listeners on another thread.** The event carries the tenant id, which the publisher takes from `CurrentTenant.require()` in its own transaction. The listener enters `TenantScope` with it before starting a transaction.
- **New module APIs that need a tenant** call `CurrentTenant.require()` first.

### Existing tests that change

- `BranchesTests.withoutATenantNoBranchExists` asserts `false` with no tenant, for both no caller and a Platform Operator. Criterion 3 reverses that behaviour, so it must assert `IllegalStateException` for both.
- `StaffDirectoryTests` constructs `StaffDirectory` directly, so its setup gains a stand-in `CurrentTenant`. Its assertions stay.

No other existing assertion should change. `TenancyTests` and `PlatformTenantScopeTests` must pass as they are.

### Tables, endpoints, events

None added or changed. No migration.

### Decision records

The build stage amends **ADR 0008**: the tenant comes from the staff member's token or, for no-login work, from `TenantScope`; the two must agree; and module APIs fail when there is no tenant. It updates the matching lines of `CLAUDE.md` (the tenant-scoped transaction invariant and the `security` module description). Both follow the decisions on C1 to C3. ADR 0012 is unaffected.

## How each constraint is met

| Constraint | Met by |
|---|---|
| Every row has a tenant | No table changes. Forced row-level security stays the enforcement; the new checks add errors on top of it. |
| Every transaction is tenant-scoped | R1 and R5. `app.tenant_id` is still set with `SET LOCAL` at the start of each transaction. The new source of the tenant is concern C1. |
| Tenant id never taken from a request body or path | R4. A web request always carries an authentication, anonymous if nothing else, so it can enter the scope only as staff of that same tenant. Onboarding remains the one exception (ADR 0012). |
| Configuration, business date and EOD are per tenant | R1. One tenant's work runs in its own scope, and `BusinessDates.today()` inside it gives that tenant's date. |
| Isolation is tested | R11, for work inside a scope and on other threads. |
| Platform operator never sees customer data | R4 and R9. |
| Every action is audited | R10 for staff actions. R7 and R8 fail before anything is read or changed. No-login work gets no audit actor here; see Out of scope. |
| Customer data stays in Indonesia | Not affected. Exception messages may name tenant ids, never row data. |
| Module boundaries | `branch` and `staff` use only the public API of `security`. `ModularityTests` checks it. |
| Ledger invariants, sharia rules, golden tests | Not touched: no money moves and nothing is calculated. |

## Out of scope

- EOD, Spring Batch, any scheduler, and any asynchronous listener. This provides only the means for them to set a tenant.
- **Who the audit log names for no-login work.** `AuditableAction` accepts only a staff member or a Platform Operator as the actor, so work in a `TenantScope` with no staff member cannot write an audit record yet. The first issue that builds such work, EOD most likely, has to add a system actor, and compliance should approve how it is recorded.
- Checking that a tenant exists. There is no tenant register, and `security` cannot read another module's table. In a scope for a well-formed but unknown tenant, `BusinessDates.today()` throws, but `Branches.exists()` returns `false`.
- Listing tenants, which a scheduler will need in order to start one run per tenant.
- `AuditLog`, which already fails without a tenant through `BusinessDates.today()`.

## Areas of concern

C1. **A tenant that does not come from a token.** ADR 0008 and `CLAUDE.md` say `app.tenant_id` is set from the authenticated user's `tenant` claim. Criterion 1 needs a second source, because no-login work has no token. Any backend code on a thread with no login could then act as any tenant.
- Option A (recommended): allow it through `TenantScope` with the limits in R3 to R5, and amend ADR 0008 and `CLAUDE.md`. Misuse would have to come from our own background code, which review covers.
- Option B: as A, and also keep a list of the classes allowed to use `TenantScope`, enforced by a test. Each new use is then a visible change to that list. It costs little, but the list is empty until EOD exists.

Owner: security
Decision: Option A (2026-12-30). A list of the classes allowed to use `TenantScope` (option B) can be added with EOD, its first user.

C2. **Whether a transaction with no tenant may begin at all.** Criterion 6 says a transaction on another thread with no tenant "fails rather than seeing an empty tenant". ADR 0008 says a transaction without a tenant "sees no rows", and `TenancyTests` asserts it.
- Option A (recommended): the transaction begins, and the module APIs called in it throw (R6, R7). This matches criterion 3 and keeps ADR 0008's rule and its tests. The weakness is that a query in a future module that forgets `CurrentTenant.require()` still sees zero rows silently; it cannot see another tenant's rows.
- Option B: a transaction with neither a tenant nor a Platform Operator throws as it begins. Nothing can forget the check. It reverses a rule of ADR 0008, changes tests that assert that rule, and needs an exemption for framework transactions that belong to no tenant, such as Spring Batch's own job tables.

The design above is written for A. Choosing B changes the first row of the transaction manager table, R11 and the list of existing tests that change.

Owner: security
Decision: Option A (2026-12-30).

C3. **Whether `BusinessDates.find()` should throw too.** It returns empty both when there is no tenant and when the tenant has no business date yet. Criterion 3's general rule covers it, but the criterion then names only `Branches` and `StaffDirectory`.
- Option A (recommended): `find()` throws `IllegalStateException` with no tenant, and stays empty for a tenant that has not been set up. Its only caller, onboarding, always has a tenant, so nothing else changes. `today()` keeps throwing in both cases.
- Option B: leave it as documented, and callers of `find()` keep having to tell the two cases apart.

Owner: product
Decision: Option A (2026-12-30).
