# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A multi-tenant core banking system that serves many Indonesian **BPRS** (sharia rural banks) from one deployment, built with production-grade foundations. Each BPRS is a **tenant** (ADR 0008). It operates under OJK regulation, DSN-MUI fatwas, and PSAK 101–112 / PAPSI accounting. MVP products: tabungan wadiah, tabungan mudharabah, deposito mudharabah, and murabahah financing. Also in scope after the MVP: rahn emas (gadai emas, ADR 0010) and transfer dana through each tenant's correspondent bank (ADR 0009).

- `GLOSSARY.md` is the domain vocabulary. Read it before naming anything, and use its terms in code, comments, and conversation.
- `docs/adr/` records the architectural decisions. Read the relevant ADR before changing ledger, persistence, module boundaries, EOD, profit sharing, or deployment.
- `docs/sdlc.md` is how work flows: issue, `intent/issue-N/spec.md`, `plan.md`, code, review. A person accepts each stage by merging its PR; never merge one yourself. Don't start on an issue's code before its spec and plan are on `main`, unless the user says to skip them.

## Commands

```bash
docker compose -f infra/docker-compose.yml up -d   # Postgres :15432, Keycloak :8180 (realm "cbs", dev logins below)
./gradlew build                                    # compile + all backend tests (needs JDK 21 and Docker for Testcontainers)
./gradlew :backend:test --tests 'id.cbs.syariah.shared.MoneyTests'   # one test class
./gradlew :backend:bootRun                         # runs with the "dev" profile: dev DB credentials + dev tenant seed
cd frontend && npm run dev | npm test | npm run build | npm run lint   # needs Node.js 22.22+
```

Dev logins (password = username). Two tenants, `bprsa` and `bprsb`, each with branches 001 and 002 and matching staff directory records seeded by `backend/src/main/resources/db/dev/R__dev_seed.sql`:

| Login | Tenant | Branch | Role |
|---|---|---|---|
| `bprsa.hq1`, `bprsa.hq2` | bprsa | 001 | hq |
| `bprsa.teller1` | bprsa | 002 | teller |
| `bprsa.spv1` | bprsa | 002 | supervisor |
| `bprsa.dps1` | bprsa | 001 | dps |
| `bprsb.hq1`, `bprsb.hq2` | bprsb | 001 | hq |
| `bprsb.teller1` | bprsb | 002 | teller |
| `bprsb.spv1` | bprsb | 002 | supervisor |
| `bprsb.dps1` | bprsb | 001 | dps |
| `platform.op1` | none | none | platform_operator (only `/api/platform/**`) |

The Postgres role `cbs_app` (the backend's login) is created by `infra/postgres/init` only when the volume is new. Upgrading from a pre-tenancy dev database means resetting it: `docker compose -f infra/docker-compose.yml down -v`, then `up -d`. V4 stops with an error rather than delete staff or added branches, so an un-reset database fails to migrate.

## Stack and layout

Java 21, Spring Boot 4.1, Gradle (Kotlin DSL), Spring Modulith, PostgreSQL, Flyway, jOOQ / Spring Data JDBC (JPA is excluded; see ADR 0004), Spring Batch for EOD, Keycloak (OIDC), and a React + TypeScript (Vite) back office. Tests use JUnit, Testcontainers, and jqwik.

```
backend/   one Spring Boot app; one package per module: ledger, customer, deposit,
           financing, profitsharing, teller, fee, shariagovernance, eod,
           reporting, migration, audit, security, branch, staff,
           approval, businessdate
frontend/  React + TS back office (teller and back-office staff only)
infra/     docker-compose (Postgres, Keycloak), images, deployment
docs/      adr/ (decisions), sdlc.md (how work flows)
intent/    one folder per issue: intent.md, spec.md, plan.md
scripts/   factory.sh, which runs the stages with headless Claude Code
```

Everything staff read on a screen is in Bahasa Indonesia; code, API and comments are in English. Screens choose their text by the `code` of a problem detail and never show the server's own. Customer data never goes to the browser's address (a CIF number or an account number may), history, storage or console; `frontend/src/test/setup.ts` checks storage and console in every test.

Modules call each other only through a module's public API or application events, and each module owns its own tables. `ModularityTests` enforces this. `shared` is the only module every other module may depend on, and it holds value types only.

Staff log in to Keycloak from the back office (authorization code + PKCE); the backend is a resource server that requires the `cbs-api` audience and, outside `/api/platform/**`, a `tenant` and a `branch` claim. The `security` module maps the token to a `StaffUser` (username, tenant, branch, `StaffRole`s), read via `CurrentStaff`; use it for branch scoping and the audit log, not the raw JWT. A `PLATFORM_OPERATOR` token carries no tenant or branch, becomes a `PlatformOperator`, and is accepted only on `/api/platform/**`.

The `security` module's transaction manager runs `SET LOCAL app.tenant_id` at the start of every transaction, from the `StaffUser`'s tenant or the enclosing `TenantScope`, so all data access must run inside a transaction (`@Transactional`); a statement outside one, or a transaction with neither, sees no tenant rows. Work with no login (EOD steps, scheduled jobs, event listeners on another thread) enters `TenantScope.callInTenant(tenantId, ...)` before its transaction starts; an event for another thread carries the tenant id its publisher got from `CurrentTenant.require()`. New tenant tables take `tenant_id ... default current_tenant_id()`, put it first in every primary and unique key, and enable and force row-level security with the `tenant_isolation` policy (see `V4__tenancy.sql`). The backend connects as `cbs_app`, or as a login granted membership in it (`grant cbs_app to <login>`), which owns no tables; Flyway migrates as the owner (`spring.flyway.user`). `DatabaseRoleCheck` refuses to start on any other login. Integration tests register `TestDatabase.SHARED`, which sets up the same two roles, and use `TestStaff` to act as a tenant's staff member. Realm changes in `infra/keycloak/cbs-realm.json` apply only on a fresh import: `docker compose -f infra/docker-compose.yml up -d --force-recreate keycloak`.

A sensitive action goes through the `approval` module (ADR 0011): the owning module checks it, calls `Approvals.request(...)` in its transaction, and registers an `ApprovalHandler` for the kind, which applies the change when a checker approves. `staff` is the example to follow. When the record belongs to a branch, pass that branch in the request (`NewApprovalRequest.branchCode`), so that other branches never see it; `customer` is the example.

A product version goes live through an approval that only the DPS role checks. Its handler calls `DpsApprovals.record(...)` (`shariagovernance`) in the same transaction and stores the id it gets on the version, which the database requires. `deposit` is the example: `Products.activate`. Cash in and out of a tabungan goes only through `TabunganCash`, for the teller module; the caller checks role, limits and over-limit approval.

EOD (ADR 0006) starts with `POST /api/eod/runs` and an approval; each run is a Spring Batch job whose steps are in `EodSteps`. A step runs in one transaction that first checks that its run is still the one at work, can be repeated, and fails only with an `EodStepFailedException` code, because Batch's tables (schema `batch`, managed by Flyway) have no tenant and must never hold a tenant's data. Work that acts as EOD enters `TenantScope.runAsSystem(tenantId, SystemActor.EOD, ...)`; `SystemAccessTests` lists who may. A product module that keeps a subledger provides a `SubledgerTotals` bean and its tenants' `control_account` rows, or EOD fails on the difference. It also provides a `SubledgerReversal` bean with the product's name, which undoes its part when a journal is reversed, or the application does not start; so does any other module that keeps records beside the journals.

## Tenancy invariants

- **Every row has a tenant.** Every business table carries `tenant_id`, inside its primary, unique and foreign keys, with row-level security forced on (ADR 0008).
- **Every transaction is tenant-scoped.** `app.tenant_id` is set with `SET LOCAL` from the authenticated user's `tenant` claim or, for work with no login, from `TenantScope`; if both are present they must agree. Code never passes a tenant id taken from a request body or path.
- **No tenant is an error, not an empty result.** Every module API that needs a tenant calls `CurrentTenant.require()` first.
- **Configuration is per tenant.** COA, journal templates, products, nisbah, fees, DPS approvals, branches, business date and EOD all belong to one tenant.
- **Isolation is tested.** Each module's tests prove that tenant B can neither read nor write tenant A's data.

## Ledger invariants

Every change that moves money preserves all of these:

- **Atomic posting.** The subledger change and its balanced journal commit in the same DB transaction, through the ledger module's posting API.
- **Append-only.** A posted journal is corrected by a reversal journal, which only an approval posts (`POST /api/journals/{number}/reversals`).
- **Balanced.** Debits equal credits for every journal.
- **Templated.** GL accounts come from the configured journal template for the transaction type, never from accounts hard-coded in code.
- **Money.** Amounts use the `Money` type (`BigDecimal`, IDR) and are stored as `NUMERIC(19,2)`. Intermediate calculations keep full precision and round once, half-up, at posting time; the remainder goes to the rounding GL account.
- **Business date.** "Today" comes from the business-date service, never the wall clock. EOD steps are idempotent and restartable.

## Sharia rules the code must encode

- Murabahah has **margin**, mudharabah has **nisbah** and **bagi hasil**, wadiah has a **bonus**. The code never models any of them as interest.
- Bagi hasil uses **revenue sharing** (ADR 0005). A deposito keeps the nisbah in force at its placement. Nisbah is versioned, and history is never overwritten.
- Bonus wadiah is set after the period through maker-checker, and 0 is valid. Rates are never shown in advance.
- **Ta'zir** is posted to dana kebajikan, never to income.
- Murabahah margin is recognised on schedule while the financing is performing (kolektibilitas 1–2), and only when cash is received at 3–5.
- Muqasah (early-settlement discount) always goes through maker-checker approval.
- A product, or any sharia-relevant parameter (akad, nisbah ranges, fees on mudharabah, bonus policy), activates only after it carries a **DPS approval** that cites its fatwa.
- Monthly fees apply to wadiah accounts. On mudharabah accounts they stay disabled unless the DPS approves them.

## Compliance constraints

- Customer data and production systems stay in Indonesia (ADR 0007). That includes any third-party logging, monitoring, or AI service.
- Every action, including viewing customer data, is written to the audit log with tenant, user, branch, business date, and timestamp.
- Staff see only their own tenant's data, and within it only their own branch unless they hold an HQ role. One exception: ACCOUNTING sees every branch's journals, in journal inquiry and to ask for and check reversals, and nothing else of other branches. The platform operator role never sees customer data.
- Sensitive actions (account opening, financing disbursement, reversals, parameter changes, over-limit cash) require maker-checker approval.

## Testing financial logic

- Each calculation (bagi hasil, bonus wadiah, schedules, margin recognition, PPh, PPAP, rounding) has golden test cases. Their expected values come from hand-worked figures signed off by the sharia/accounting expert. When a golden test fails, the code must be fixed to produce the signed-off figure; the expected value changes only through a new sign-off.
- Ledger invariants have jqwik property tests.
- Behaviour that spans days is covered by EOD scenario tests that run across several business dates.

## Verifying your work

Before calling a task complete, run these and report their real results:

- Backend: `./gradlew build` ends with `BUILD SUCCESSFUL`.
- Frontend, if touched: `npm test`, `npm run lint` and `npm run build` in `frontend/` all exit 0.

When a test fails, fix the code, not the test. Never skip, weaken or delete a test to get a pass. For a bug, first write a test that fails because of it.
