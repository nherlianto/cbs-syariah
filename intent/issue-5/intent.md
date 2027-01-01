# Intent: Maker-checker approval

Source: issue #5, captured 2027-01-01.

### Goal
Build the `approval` module (ADR 0011). Staff Member create and update are its first kinds of Approval Request.

### Acceptance criteria
1. `POST /api/users` and `PUT /api/users/{id}` no longer apply the change: they return 202 with the Approval Request id. The change applies only when a checker approves.
2. An Approval Request holds tenant, kind, subject, maker, before and after values, status (Pending, Approved, Rejected, Withdrawn, Expired), and timestamps. It has `tenant_id` and forced RLS.
3. `GET /api/approvals` lists the requests the caller may check plus those the caller made, with before and after values.
4. `POST /api/approvals/{id}/approve` applies the change through the owning module's handler. The maker, or the Staff Member the request is about, gets 403. For staff kinds, the checker must be another HQ Staff Member of the same tenant.
5. `POST /api/approvals/{id}/reject` needs a reason (400 without one). `POST /api/approvals/{id}/withdraw` is for the maker only.
6. A Staff Member has at most one Pending Approval Request (a second gets 409). Approving when the current state no longer matches "before" gets 409, and the request stays Pending.
7. If the Keycloak call fails on approval, nothing is applied, the request stays Pending with the error recorded, and approving again is safe.
8. A request expires after 5 business days (configurable). Expiry is checked when a request is listed or acted on; an EOD sweep comes with the eod module.
9. Make, approve, reject, withdraw and expire are each audited with the approval request id.
10. Tests for each criterion, including cross-tenant.

### Boundaries
- Depends on #12. Other modules' kinds come later; only staff kinds here.
- security-reviewer must PASS.

