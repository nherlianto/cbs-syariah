# Keycloak owns staff access; the CBS is its only writer

What decides a Staff Member's access (their login, realm roles, branch, and whether they are enabled) is held in Keycloak, because the backend reads roles and branch from the access token on every request. The staff directory keeps a mirror of the branch and status for listing and filtering, but the CBS changes them in Keycloak through the Admin API, using a confidential `cbs-api-admin` client limited to `manage-users`, `view-users` and `query-users`. A change is applied only after maker-checker approval (ADR 0011). Because of this, the CBS is the only writer: bank IT must not change roles, branch or enabled status in the Keycloak admin console, since such changes would skip maker-checker and the audit log.

## Considered Options

- **Roles and branch in the CBS database.** This would remove the duplicate copy, but the backend would have to look up access on every request instead of trusting the token, and Keycloak would hold only passwords.

## Consequences

- Applying an approved change touches two systems. The Keycloak call is made last, inside the database transaction, and it must be idempotent (set the state, never toggle it) so that retrying a failed approval is safe.
- An access token carries roles and branch for up to its lifespan (5 minutes). Changes that remove access also end the Staff Member's Keycloak sessions; added roles take effect on the next token refresh.
- New Staff Members set their own password through a Keycloak email, so passwords never pass through the CBS. The SMTP server must sit in Indonesia (ADR 0007).
