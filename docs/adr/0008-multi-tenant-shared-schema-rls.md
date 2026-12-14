# Many BPRS on one deployment: shared schema, tenant_id on every row, row-level security

The system now serves many BPRS from one deployment instead of a single bank. Each BPRS is a **tenant**. Expected load is about 100,000 transactions a day across all tenants, which averages roughly 3.5 per second over an 8-hour business day and stays well under 50 per second at peak. One PostgreSQL cluster handles that easily, so ADR 0002 (one application, one database) still holds.

We considered three ways to isolate tenants:

- **Database per tenant.** Strongest isolation, but every migration, backup, connection pool and EOD run multiplies by the number of tenants. Too costly to run for many small BPRS.
- **Schema per tenant.** Flyway has to migrate hundreds of schemas, and cross-tenant platform reporting needs dynamic SQL. The operating burden grows with every tenant added.
- **Shared schema with `tenant_id` (chosen).** One set of tables and one migration run. Every business table carries `tenant_id`, and PostgreSQL row-level security makes a missing filter fail closed instead of leaking another bank's data.

## Rules

- Every business table has `tenant_id` (not null). It is part of every primary key, unique key and foreign key that identifies business data, so a row can never reference another tenant's row. Branch codes, account numbers, CIF numbers and GL account codes are unique per tenant, not globally.
- Every business table has `ENABLE` and `FORCE ROW LEVEL SECURITY` with a policy `tenant_id = current_setting('app.tenant_id')::…`. The application connects as a role that does not own the tables, so the policy always applies.
- The application sets `app.tenant_id` with `SET LOCAL` at the start of every transaction, from the authenticated user's `tenant` claim. A transaction without a tenant sees no rows.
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
