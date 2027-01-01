# Intent: Ledger core: chart of accounts, journal templates and posting

Source: issue #19, captured 2027-01-01.

### Goal
Build the `ledger` module's posting API (ADR 0003, ADR 0013), so product modules can post balanced, templated journals in the same transaction as their subledger change.

### Acceptance criteria
1. Tables for GL accounts (the tenant's chart of accounts), journal templates (versioned; lines of role, debit or credit, GL account), journals and journal lines. All carry `tenant_id` with forced row-level security. Amounts are `NUMERIC(19,2)`.
2. A synthetic test COA and templates, marked "synthetic, not for production", loaded only by tests and the dev seed. Accounts: Kas, Kas Teller, RAK, a control account for each MVP product, margin income, dana kebajikan, and the rounding account. Templates: `TABUNGAN_CASH_DEPOSIT` and `TABUNGAN_CASH_WITHDRAWAL` for tabungan wadiah and tabungan mudharabah.
3. `Ledger.post(...)` takes a transaction type, a product, an idempotency key, a reference, and amounts by role, each with a branch. It resolves GL accounts from the template version in force on the current business date and returns the posted journal's number. Code never names a GL account.
4. Posting again with the same idempotency key, in the same tenant, returns the existing journal and posts nothing.
5. A journal carries the tenant's current business date, the wall-clock time, the template version, the reference and the acting staff member. Journals and journal lines can't be updated or deleted: the application's database role has no UPDATE or DELETE grant on them.
6. A journal must balance, or it is rejected and nothing is posted. This is checked in code and enforced in the database.
7. When a journal's lines fall in more than one branch, the ledger adds RAK lines so that each branch's debits equal its credits.
8. Journal numbers are gapless per tenant, from a counter row taken in the posting transaction. A rolled-back posting doesn't use up a number.
9. `GET /api/journals` (filtered by date range, reference or GL account; paged) and `GET /api/journals/{number}`. Branch staff see only lines of their own branch; HQ and ACCOUNTING see the whole tenant. Each inquiry is audited as a view. There is no posting endpoint.
10. jqwik property tests: any accepted journal balances overall and within each branch; any unbalanced journal is rejected and leaves no trace; numbers stay gapless across concurrent and rolled-back postings.
11. Cross-tenant tests: tenant B can't read tenant A's journals, post with A's templates, or reuse A's idempotency keys or journal numbers.

### Boundaries
- Depends on #6 (audit log) and on ADR 0013 (PR #18) being merged.
- No reversals (L2), template maintenance API (L3), EOD snapshots (L4), or product subledgers.
- security-reviewer must PASS.

