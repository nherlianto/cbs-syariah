# Plan: Tenant scope for work outside a staff request

From: intent.md and spec.md (issue #16). C1, C2 and C3 are all decided as option A.

Main paths are under `backend/src/main/java/id/cbs/syariah/`, test paths under `backend/src/test/java/id/cbs/syariah/`. There is no migration, no new dependency and no frontend change.

## Files that change

### `security` module

| File | Change |
|---|---|
| `security/ThreadTenant.java` (new, package-private) | The one holder of the explicit tenant, and the one place that works out a thread's tenant. See below. |
| `security/TenantScope.java` (new, public) | `@Component public final class` with `<T> T callInTenant(String tenantId, Supplier<T> action)` and `void runInTenant(String tenantId, Runnable action)`. Checks who may enter, then delegates to `ThreadTenant.callIn`. |
| `security/PlatformTenantScope.java` | Keeps its public API, its Platform Operator check and its messages. Its own `ThreadLocal`, its other checks and `current()` go; it delegates to `ThreadTenant.callIn`. |
| `security/TenantScopedTransactionManager.java` | Overrides `doBegin` to resolve the tenant before calling `super.doBegin`. `prepareTransactionalConnection` sets `app.tenant_id` from the same method. |
| `security/CurrentTenant.java` (new, public) | `@FunctionalInterface` with `String require()`. An interface, like `Branches` and `BusinessDates`, so unit tests can pass a lambda. |
| `security/JooqCurrentTenant.java` (new, package-private) | The `@Component` that implements it. |
| `security/package-info.java` | Describes `TenantScope` and `CurrentTenant`. |

**`ThreadTenant`** has two static methods over a plain `ThreadLocal<String>`. It must not be an `InheritableThreadLocal` (R2).

- `Optional<String> find()` returns the staff member's tenant (`CurrentStaff.find()`), else the explicit tenant, else empty. If both are present and differ, it throws `IllegalStateException`.
- `<T> T callIn(String tenantId, Supplier<T> action)` checks in this order, sets the holder, runs the action, and clears the holder in `finally`:
  1. The id is null or does not match `StaffTokenValidator.TENANT_ID`: `IllegalArgumentException`.
  2. `TransactionSynchronizationManager.isActualTransactionActive()`: `IllegalStateException`, "must be entered outside a transaction".
  3. The holder is already set: `IllegalStateException`, "does not nest".
  4. The thread's staff member belongs to another tenant: `IllegalStateException`.

`PlatformTenantScopeTests` checks the wording of 2 and 3, so keep it.

**`TenantScope`** reads `SecurityContextHolder.getContext().getAuthentication()` before calling `callIn`. It admits `null` or a `StaffAuthenticationToken`; anything else, including an `AnonymousAuthenticationToken`, gets `AccessDeniedException`. A staff member of another tenant therefore gets `IllegalStateException` (R5), not `AccessDeniedException`.

**`TenantScopedTransactionManager`**: `DataSourceTransactionManager.doBegin` wraps everything thrown inside it, `prepareTransactionalConnection` included, in `CannotCreateTransactionException`. So the override is:

```java
@Override
protected void doBegin(Object transaction, TransactionDefinition definition) {
    ThreadTenant.find(); // throws here, before a connection is taken, if the thread names two tenants
    super.doBegin(transaction, definition);
}
```

`prepareTransactionalConnection` calls `ThreadTenant.find().orElse("")` again. Both calls run on the same thread with nothing in between, so they agree, and no state has to be passed from one to the other.

**`JooqCurrentTenant.require()`**:

1. If no actual transaction is active, throw `IllegalStateException`. It must not be `@Transactional`: that would begin a transaction and hide the caller's missing one.
2. Run `select current_tenant_id()` through the `DSLContext`, which uses the transaction's connection.
3. If the result is null, throw `IllegalStateException`.
4. If `ThreadTenant.find()` is present and differs from the result, throw `IllegalStateException`. A thread that names no tenant is not a conflict.
5. Return the result.

Messages may name tenant ids, never row data.

### Other modules

| File | Change |
|---|---|
| `branch/internal/JooqBranches.java` | Takes `CurrentTenant`. `exists` calls `require()` first, before the `null` check. |
| `branch/Branches.java` | Javadoc: throws `IllegalStateException` without a tenant, replacing "never true without a tenant". |
| `eod/internal/JooqBusinessDates.java` | Takes `CurrentTenant`. `find()` calls `require()` first; `today()` gets the check through `find()`. Javadoc updated. |
| `eod/BusinessDates.java` | Javadoc: `find()` throws without a tenant, and is empty only when the tenant has no business date. |
| `staff/StaffDirectory.java` | Takes `CurrentTenant` and checks it first in each of the five operations. See below. |

`StaffDirectory` gets two private helpers:

- `Actor actingInTheirTenant(StaffUser actor)`: calls `currentTenant.require()`, then `Actor.of(actor)`, and throws `IllegalStateException` if the two tenants differ. It is the first statement of `create`, `find`, `list` and `update`, which then use the `Actor` it returns. `find` and `list` build their `Actor` last today, so this moves up.
- `void requireTenant(String tenantId)`: throws `IllegalStateException` if `currentTenant.require()` is not `tenantId`. It is the first statement of `createFirstHqStaff`, before the operator null check, and `actingInTheirTenant` can use it too.

`StaffErrorHandler` does not change: `IllegalStateException` stays unmapped and gives a 500.

### Documents

- `docs/adr/0008-multi-tenant-shared-schema-rls.md`, the `SET LOCAL` rule. Say that the tenant comes from the staff member's `tenant` claim or, for work with no login, from `TenantScope`; that the two must agree; that a transaction without a tenant still begins and sees no rows; and that module APIs which need a tenant call `CurrentTenant.require()` and throw. Mention that onboarding is the ADR 0012 exception. Add the rule for event listeners on another thread: the event carries the tenant id from `CurrentTenant.require()`, and the listener enters `TenantScope` before its transaction starts.
- `CLAUDE.md`: the same change to the "Every transaction is tenant-scoped" invariant and to the paragraph on the `security` module's transaction manager. Keep "code never passes a tenant id taken from a request body or path".

### Tests

| File | Change |
|---|---|
| `security/TestStaff.java` | `callWith` becomes package-private, so tests in `security` can use an anonymous authentication. |
| `security/TenantScopeTests.java` (new) | The scope, conflicts, threads and isolation, against the real database. |
| `security/CurrentTenantTests.java` (new) | Each case of `require()`, against the real database. |
| `security/TenantScopeWebRequestTests.java` (new) | An anonymous web request cannot enter the scope. |
| `branch/BranchesTests.java` | `withoutATenantNoBranchExists` now expects `IllegalStateException` for both callers, and is renamed `withoutATenantTheLookupFails`. New cases for `null`, other threads and scopes. |
| `eod/BusinessDatesTests.java` | New cases for `find()`. Existing ones stay. |
| `staff/StaffDirectoryTests.java` | `setUp` passes a stand-in `CurrentTenant` that returns `ujia`; the new cases build their own directory with another stand-in and mocked collaborators. Existing assertions stay. New cases for R7 and R8. |
| `staff/StaffDirectoryTenantTests.java` (new) | `StaffDirectory` on other threads and in scopes, against the real database, with `InMemoryStaffAccounts.Config`. |
| `src/test/resources/config/application.properties` | `spring.datasource.hikari.minimum-idle=1`. Added during the build: each Spring test class keeps its own context and connection pool, and one more class at 10 idle connections each used up the shared container's 100, failing unrelated tests. |

No other existing test changes. `TenancyTests` and `PlatformTenantScopeTests` pass unedited.

## Order of work

Write each step's tests first and see them fail. Each step ends with `./gradlew build` passing, and is one commit.

1. **`ThreadTenant`, with `PlatformTenantScope` and the transaction manager moved onto it** (R5, R9). Test first: a Platform Operator enters `PlatformTenantScope` for tenant B, and inside it the thread becomes staff of tenant A; beginning a transaction throws `IllegalStateException`, where today it picks A. Put this test in `TenantScopeTests`, since `PlatformTenantScopeTests` stays as it is.
2. **`TenantScope`** (R1 to R5), with `TenantScopeTests` and `TenantScopeWebRequestTests`.
3. **`CurrentTenant`** (basis for R6 to R8), with `CurrentTenantTests`.
4. **`Branches`** (R6, R11). This is the step that changes the one reversed assertion.
5. **`BusinessDates.find()`** (C3).
6. **`StaffDirectory`** (R7, R8, R11), with its unit and database tests.
7. **ADR 0008, `CLAUDE.md` and `security/package-info.java`.**
8. **Verify and review.** Run `./gradlew build` once more and report its result. Then run spec-reviewer, test-reviewer and security-reviewer. The intent requires security-reviewer to PASS.

### Writing the thread tests

- Use `Executors.newSingleThreadExecutor()`, submit the work, and assert on the cause of the `ExecutionException`. Shut the executor down in `finally`. One thread makes "the same pooled thread" certain.
- For "even when the thread that started the work had a tenant", submit from inside `callAs(STAFF_A, ...)` and again from inside `tenantScope.callInTenant(...)`.
- `StaffDirectory` writes audit records, and `audit_record` is append-only. Compare against a baseline id, as `KeycloakWriteThroughTests` does, rather than counting all rows.
- Seed and clean up through `TestDatabase.SHARED.owner()`, and never assert isolation through it: the owner bypasses row-level security.

### Writing the web request test

The spec relies on a web request always carrying an authentication. `/actuator/health` is the only path open to anonymous callers. Register a test filter that runs after the security filter chain and tries `tenantScope.callInTenant("ujia", ...)` on that path, recording what it throws. Call the path without a token through `MockMvc`, and expect the filter to have run and recorded `AccessDeniedException`.

## Risks

- **Riskiest step: 1.** Every transaction in the application passes through the transaction manager. A mistake there can fail all requests or, worse, set the wrong tenant. `TenancyTests`, `PlatformTenantScopeTests` and the API integration tests all cover it unedited, and it is done first and alone.
- **A tenant left on a pooled thread.** The next job would run as the wrong bank. `callIn` clears the holder in `finally`, scopes do not nest so there is no earlier value to restore, and the pooled-thread tests cover both return and throw.
- **Any backend code with no login can act as any tenant (C1).** Accepted, with the limits of R3 to R5. Nothing in this change calls `TenantScope` outside tests. The list of allowed users comes with EOD.
- **A future query that forgets `CurrentTenant.require()` still sees zero rows silently (C2).** Accepted; it cannot see another tenant's rows. ADR 0008 and `CLAUDE.md` state the rule.
- **A Platform Operator authentication set inside a `TenantScope`.** An operator cannot enter the scope, but the spec's table looks only at the staff member and the explicit tenant when a transaction begins, so such a transaction would keep the scope's tenant. Only our own code could do this, by replacing the security context midway. Point it out to security-reviewer; do not change the rule without a decision, as that departs from the spec.
- **One more small query** for each `Branches`, `BusinessDates` and `StaffDirectory` call. The spec accepts this. Do not cache the value: the point is to report what the database enforces.
- **Error order in `StaffDirectory`.** The tenant check now comes before validation and lookup. Real requests always pass it, so their responses do not change; `StaffApiIntegrationTests` and `KeycloakWriteThroughTests` show this.

Alternatives not taken:

- **Merging `TenantScope` and `PlatformTenantScope`.** They admit opposite callers, and one class with a mode is easier to misuse.
- **Making `CurrentTenant` read the thread instead of the database.** It would miss a transaction begun for someone else, and a missing transaction.
- **Checking the conflict only in `prepareTransactionalConnection`.** Callers would get `CannotCreateTransactionException`, not the `IllegalStateException` of R5.
- **Refusing to begin a transaction with no tenant** (C2 option B). Decided against.

## Proof

Test names may be adjusted to read well; what each proves may not.

| Requirement | Test that proves it |
|---|---|
| R1 | `TenantScopeTests.transactionsInsideTheScopeSeeAndWriteOnlyThatTenant`: with no login, two transactions in one scope both read that tenant's rows, and a row inserted without naming a tenant gets it. Run through both `callInTenant` and `runInTenant`. |
| R2 | `TenantScopeTests.theScopeEndsWhenTheActionReturnsOrThrows`: a later transaction on the same thread sees no rows. `TenantScopeTests.workHandedToAnotherThreadDoesNotInheritTheScope`. |
| R3 | `TenantScopeTests.malformedTenantIdsAreRefused` (null, empty, upper case, a quote, one character), `theScopeCannotStartInsideATransaction`, and `scopesDoNotNest`: `TenantScope` in itself, and the holder shared with `PlatformTenantScope` (enter `TenantScope` with no login, then try `PlatformTenantScope` as an operator, and the reverse with the login cleared). |
| R4 | `TenantScopeTests.onlyNoLoginOrStaffOfTheSameTenantMayEnter`: a Platform Operator, an anonymous token and another kind of token get `AccessDeniedException`, and the action does not run. `TenantScopeWebRequestTests.anAnonymousRequestCannotEnterTheScope`. |
| R5 | `TenantScopeTests.staffOfAnotherTenantCannotEnterAndNothingRuns`, `staffOfTheSameTenantMayEnter`, `aStaffMemberWhoChangesInsideTheScopeFailsTheNextTransaction` (exactly `IllegalStateException`; the callback does not run, and the thread's next valid transaction works), and the `PlatformTenantScope` conflict from step 1. |
| Design: `CurrentTenant` | `CurrentTenantTests`: returns the tenant for staff, in a `TenantScope` and in a `PlatformTenantScope`; throws outside a transaction even for logged-in staff, in a transaction with no tenant, and when the thread's staff member changes to another tenant inside the transaction. |
| R6 | `BranchesTests.withoutATenantTheLookupFails`: no caller and a Platform Operator, with a known code, an unknown code and `null`. `unknownBranchCodesDoNotExist` stays as it is. |
| R7 | `StaffDirectoryTests.withoutATenantEveryOperationFailsBeforeAnythingElse`: all five operations, each with input that would otherwise be rejected, and mocked collaborators that must receive no calls (`verifyNoInteractions` on the repository, branches, business dates, events and accounts). `StaffDirectoryTenantTests.withoutATenantEveryOperationFails` against the database, with no rows or audit records written. |
| R8 | `StaffDirectoryTests.anActorOfAnotherTenantIsRefusedBeforeAnythingElse`: the four staff operations, plus `createFirstHqStaff` for a tenant other than the transaction's, with the same no-calls check. `StaffDirectoryTenantTests.anActorOfAnotherTenantIsRefused` against the database: tenant B's actor in tenant A's transaction. |
| R9 | `TenancyTests.aPlatformOperatorSeesNoTenantRows`, all of `PlatformTenantScopeTests`, and the onboarding tests in `KeycloakWriteThroughTests`, all unedited. These guard existing behaviour, so they pass before the change too. |
| R10 | `StaffApiIntegrationTests`, `AuditLogIntegrationTests` and `KeycloakWriteThroughTests`, unedited. Also guards. |
| R11, no tenant on another thread | `BranchesTests.onAnotherThreadWithoutATenantTheLookupFails` and `StaffDirectoryTenantTests.onAnotherThreadWithoutATenantEveryOperationFails`, with the submitting thread having a staff member, then a scope. |
| R11, scope on another thread | `BranchesTests.onAnotherThreadInsideAScopeTheTenantsBranchesExist` and `StaffDirectoryTenantTests.onAnotherThreadInsideAScopeTheTenantsStaffAreSeen`. |
| R11, cross-tenant | `TenantScopeTests.workScopedToTenantBCannotReadOrWriteTenantA`: select, update and delete touch no rows, inserting a row for A fails on row-level security, and A's rows are unchanged when read as the owner. `StaffDirectoryTenantTests.inTenantBsScopeTenantAsStaffAreNotFound`. |
| R11, pooled thread | `TenantScopeTests.scopesOnOnePooledThreadEachSeeOnlyTheirOwnTenant`: A then B on one thread, repeated with A throwing, then a transaction with no scope that sees no rows. |
| C3 | `BusinessDatesTests.withoutATenantFindFails` (no caller and a Platform Operator), `findIsEmptyForATenantWithNoBusinessDate`, and `insideAScopeTodayIsThatTenantsBusinessDate`. `withoutATenantThereIsNoBusinessDate` stays as it is. |
| Module boundaries | `ModularityTests`, unedited. |

Golden, jqwik and EOD scenario tests do not apply: no money moves, nothing is calculated, and EOD does not exist yet.
