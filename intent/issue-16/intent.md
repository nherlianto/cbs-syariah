# Intent: Tenant scope for work outside a staff request

Source: issue #16, captured 2026-12-30.

## Goal

Work that does not run inside a staff member's request still runs in the right tenant, and fails loudly when it has none. This covers event listeners on other threads, scheduled jobs and EOD steps. Found in the review of #14 (finding 4).

Today the tenant of a transaction comes only from the current thread's logged-in staff member. A transaction started anywhere else silently sees zero rows. For example, `Branches.exists()` returns `false` instead of failing.

## Acceptance criteria

1. The `security` module offers a way to run work as a given tenant, for code with no staff member, such as an EOD step for one tenant. Inside it, transactions set `app.tenant_id` to that tenant.
2. If a transaction has both a staff member and an explicit tenant, and they differ, it throws instead of picking one.
3. Module APIs that need a tenant throw `IllegalStateException` when there is none, as `BusinessDates.today()` already does, instead of returning empty results or `false`. This covers `Branches` and `StaffDirectory`.
4. `StaffDirectory` checks that the acting staff member's tenant is the transaction's tenant, and throws if not.
5. A Platform Operator's requests still run with no tenant and see no tenant rows (ADR 0008).
6. Tests for each criterion, including work on another thread: a transaction there with no tenant set fails rather than seeing an empty tenant.

## Boundaries

- Depends on #11 (PR #14) being merged.
- Do not build EOD or any scheduler; only the means for them to set a tenant.
- security-reviewer must PASS.
