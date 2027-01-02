# Intent: Journal reversals through maker-checker

Source: issue #20, captured 2027-01-02.

### Goal
Correct a posted journal with a reversal (ADR 0003, ADR 0013), approved by a checker.

### Acceptance criteria
1. `POST /api/journals/{number}/reversals` creates an Approval Request (202) with a required reason. Only ACCOUNTING or HQ may make one.
2. On approval, a reversal journal posts on the current business date. It offsets every line of the original, in the same branches and on the same GL accounts, and links to it.
3. A journal can be reversed once (a second request gets 409), and a reversal journal can't be reversed (409).
4. The maker can't check their own request (ADR 0011). For reversals, the checker must be ACCOUNTING or HQ of the same tenant.
5. Inquiry shows each journal's reversal and each reversal's original.
6. Tests for each criterion, including cross-tenant.

### Boundaries
- Depends on #19 and #5 (approval).
- security-reviewer must PASS.

