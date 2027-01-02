# Many BPRS on one deployment: shared schema, tenant_id on every row, row-level security

The system now serves many BPRS from one deployment instead of a single bank. Each BPRS is a **tenant**. Expected load is about 100,000 transactions a day across all tenants, which averages roughly 3.5 per second over an 8-hour business day and stays well under 50 per second at peak. One PostgreSQL cluster handles that easily, so ADR 0002 (one application, one database) still holds.

We considered three ways to isolate tenants:

- **Database per tenant.** Strongest isolation, but every migration, backup, connection pool and EOD run multiplies by the number of tenants. Too costly to run for many small BPRS.
- **Schema per tenant.** Flyway has to migrate hundreds of schemas, and cross-tenant platform reporting needs dynamic SQL. The operating burden grows with every tenant added.
- **Shared schema with `tenant_id` (chosen).** One set of tables and one migration run. Every business table carries `tenant_id`, and PostgreSQL row-level security makes a missing filter fail closed instead of leaking another bank's data.

## Rules

- Every business table has `tenant_id` (not null). It is part of every primary key, unique key and foreign key that identifies business data, so a row can never reference another tenant's row. Branch codes, account numbers, CIF numbers and GL account codes are unique per tenant, not globally.
- Spring Batch's own tables, in the schema `batch`, are the one exception (issue #21). They are bookkeeping of the platform and have no `tenant_id`, so they hold only run ids, approval request ids, dates, step names, statuses and fixed error codes: never an amount, a name or an exception's text. No other table may join them.
- Every business table has `ENABLE` and `FORCE ROW LEVEL SECURITY` with a policy `tenant_id = current_setting('app.tenant_id')::…`. The application connects as a role that does not own the tables, so the policy always applies.
- The application sets `app.tenant_id` with `SET LOCAL` at the start of every transaction. The tenant is the one in the staff member's `tenant` claim or, for work with no login (an EOD step, a scheduled job, an event listener on another thread), the one named to `TenantScope`. If a thread has both and they differ, the transaction does not begin. Only a thread with no authentication, or staff of that same tenant, may enter a `TenantScope`, so once a web request is past the security filter chain, its own thread cannot name another tenant this way. That check cannot see where a tenant id came from on a thread the request hands work to, so code must never pass on one taken from request input. Onboarding by the Platform Operator is the one exception, through its own scope (ADR 0012).
- A transaction without a tenant still begins, and sees no rows. So that this is not mistaken for missing data, every module API that needs a tenant first calls `CurrentTenant.require()`, which throws when the transaction has none.
- A process that writes in its own name, such as EOD, enters through `TenantScope.runAsSystem` as a System Actor. Only a thread with no login may, and journals and audit records name the actor in place of a staff member, with no branch.
- An event handled on another thread carries the tenant id, which the publisher takes from `CurrentTenant.require()` in its own transaction. The listener enters `TenantScope` with it before its transaction starts; a thread never inherits a tenant.
- Tenant-level configuration is data, not code: chart of accounts, journal templates, products, nisbah, fees and DPS approvals belong to a tenant. A new tenant starts from a reference COA and template set copied at onboarding. Each BPRS has its own DPS, so a DPS approval only activates products of its own tenant.
- Business date and EOD are per tenant (amends ADR 0006). One tenant's EOD never blocks or delays another's, and customer transactions are held only for the tenant whose EOD is running.
- Keycloak uses one realm with a `tenant` claim on every staff user. A staff member belongs to exactly one tenant; HQ means HQ of that tenant.
- A separate **platform operator** role onboards tenants and runs the platform. It never reads customer data; support access to a tenant's data needs that tenant's maker-checker approval and is audited like any other access.
- The audit log carries `tenant_id`, and each tenant can export its own audit trail.

## Consequences

- Every module's tests include a cross-tenant check: data written under tenant A is invisible, and unwritable, under tenant B.
- The current single-row `business_date` table becomes one row per tenant in a new migration.
- Because `tenant_id` is in every row, a tenant that outgrows the shared cluster, or whose regulator requires it, can be moved to its own database by copying its rows.
- Each BPRS stays responsible to OJK for its use of an IT service provider. Isolation tests, per-tenant audit export and data residency in Indonesia (ADR 0007) are the evidence a tenant needs for that.
