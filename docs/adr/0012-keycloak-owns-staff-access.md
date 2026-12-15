# Keycloak owns staff access; the CBS is its only writer

What decides a Staff Member's access (their login, realm roles, tenant, branch, and whether they are enabled) is held in Keycloak, because the backend reads roles, tenant and branch from the access token on every request. The staff directory keeps a mirror of the branch and status for listing and filtering, but the CBS changes them in Keycloak through the Admin API, using a confidential `cbs-api-admin` client limited to `manage-users`, `view-users` and `query-users`. A change is applied only after maker-checker approval (ADR 0011). Because of this, the CBS is the only writer: bank IT must not change roles, branch or enabled status in the Keycloak admin console, since such changes would skip maker-checker and the audit log.

## Tenants in one realm

All tenants share one realm (ADR 0008), and Keycloak has no row-level security: the `cbs-api-admin` client can change any tenant's staff. So the CBS checks, before every Admin API call, that the target user's `tenant` attribute is the caller's tenant, and answers as if the user did not exist when it is not. A user's `tenant` and username never change after creation. Usernames are unique across the realm, so each carries its tenant's prefix (e.g. `bprsx.teller1`). A tenant's first two HQ Staff Members are created by the Platform Operator at onboarding, without approval; every later change goes through that tenant's maker-checker. Platform Operators belong to no tenant: their tokens carry no `tenant` claim and are accepted only on the platform endpoints, so they never reach tenant data.

## Considered Options

- **Roles and branch in the CBS database.** This would remove the duplicate copy, but the backend would have to look up access on every request instead of trusting the token, and Keycloak would hold only passwords.
- **A realm per tenant.** Keycloak would isolate tenants itself, but ADR 0008 chose one realm with a `tenant` claim, so the backend would need one issuer and key set per tenant.

## Consequences

- Applying an approved change touches two systems. The Keycloak call is made last, inside the database transaction, and it must be idempotent (set the state, never toggle it) so that retrying a failed approval is safe.
- The backend validates access tokens itself, so a token keeps its roles and branch until it expires (5 minutes). Changes that remove access also end the Staff Member's Keycloak sessions, which stops the token being refreshed; access is gone within 5 minutes, not at once. Added roles take effect on the next token refresh. Keycloak's enabled flag is the only login gate; the backend does not also check the directory on each request.
- New Staff Members set their own password through a Keycloak email, so passwords never pass through the CBS. The SMTP server must sit in Indonesia (ADR 0007).
- Onboarding is the one place a tenant comes from a request path rather than a token (`POST /api/platform/tenants/{code}/hq-staff`). Only a Platform Operator's request can scope its transactions to that tenant, and only for that call; it answers with the new Staff Members' ids and usernames, nothing more. Its audit records name the Platform Operator, with no branch.
- If Keycloak fails partway, the CBS undoes the Keycloak calls it already made, and does the same if the database transaction then rolls back. An undo that itself fails is logged for bank IT to fix by hand. Ended sessions cannot be undone, which is harmless.
- A Keycloak user of the tenant with no directory entry (left behind by a failed attempt) is taken over by a new Staff Member of the same username only while nobody could have used it: it has no credentials, no groups and no roles beyond those asked for. Otherwise the create is refused.
- Keycloak requires emails to be unique across the realm, so one person cannot be a Staff Member of two tenants under the same email, and a create refused because the email is taken tells the caller that some user already has it. Only staff emails are exposed this way, never customer data.
- Without fine-grained admin permissions, `manage-users` covers every user in the realm, the Platform Operator's included. The per-call tenant check confines the CBS, not the client: a leaked `cbs-api-admin` secret would expose the whole realm. The secret comes from the environment, is kept in a secrets store in Indonesia and rotated; the dev realm file must never be imported elsewhere, since it reads the secret from `CBS_API_ADMIN_SECRET`.
