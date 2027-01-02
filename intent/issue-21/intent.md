# Intent: EOD foundation: business date, GL snapshots and the control-account check

Source: issue #21, captured 2027-01-02.

### Goal
Start the `eod` module (ADR 0006, ADR 0008): a per-tenant EOD that snapshots GL balances, checks subledgers against their control accounts, and advances the business date.

### Acceptance criteria
1. Spring Batch is added as `spring-boot-starter-batch-jdbc`, with its schema managed by Flyway.
2. An EOD run is for one tenant and one business date. While it runs, that tenant's postings are refused (`eod_running`); other tenants are unaffected.
3. A step writes the GL balance per account and branch for the date being closed. `Ledger` gains "balance as of now", computed as the last snapshot plus today's lines.
4. A step compares each product's subledger total with its control account, per branch, through an interface product modules implement. With no products yet, only an empty implementation exists. A mismatch fails EOD and the business date doesn't advance.
5. The business date advances only when every step succeeds. Re-running a failed or completed EOD for the same date neither double-processes nor skips anything.
6. HQ starts EOD through an API, as a maker-checker action.
7. EOD scenario tests across several business dates, including a failure and restart, and a run for tenant A while tenant B keeps posting.

### Boundaries
- Depends on #19 and #16 (tenant scope for work outside a staff request).
- No accruals, kolektibilitas, maturities or distributions; those come with their products.
- security-reviewer must PASS.

### Added in a comment on the issue

Found while designing #16 (spec in #26): work that runs with no logged-in staff member, such as an EOD step, can't write an audit record yet. `AuditableAction` accepts only a staff member or a Platform Operator as the actor.

#16 leaves this out of scope. Before EOD does anything that must be audited, the audit log needs a system actor, and compliance should approve how it is recorded.
