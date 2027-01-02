# Intent: Tabungan wadiah: products, opening accounts, balances and movements

Source: issue #53, captured 2027-01-02.

## Problem

A BPRS cannot open a savings account yet. Customers (#35, #42), approvals (#5), the ledger (#19), EOD (#21) and journal reversals (#20) exist, but the `deposit` module is empty, so no customer can hold a product. Tabungan wadiah is the first MVP product, and the simplest: a safekeeping akad with no nisbah and no bagi hasil.

## Proposed outcome

Branch staff can open a tabungan wadiah for a customer, with a second staff member approving, and see its balance and movements. The account is ready for the teller module to move cash in and out of it.

1. A BPRS can set up its tabungan wadiah products. A product can be used only once it carries a DPS approval that cites its fatwa. Earlier versions are kept.
2. Opening an account makes an Approval Request. The account exists only once a checker approves it. It belongs to one customer, one product and one branch, and gets a number that is unique in the tenant.
3. Staff can open an account from a customer's record, see a customer's accounts, and see one account's balance and movements. The same limits by role and branch apply as for customers.
4. Other modules can move cash into and out of an account through the module's public API. The balance and its balanced journal commit together, and repeating a call never moves money twice.
5. The balance never goes below zero, also when two withdrawals arrive together.
6. EOD compares the product's total per branch with its control account, and completes when they agree.
7. Reversing a journal undoes its effect on the account's balance, or refuses and changes nothing.
8. Nowhere is a bonus or a rate shown or promised.
9. Every opening, movement and view is in the audit log.
10. Tests for each criterion, including cross-tenant and cross-branch.

## Affected users and systems

- Roles: TELLER, BACKOFFICE, SUPERVISOR, HQ and DPS. The platform operator and ACCOUNTING get no access to accounts.
- Modules: `deposit`, `shariagovernance` and the `frontend`. `teller` will be the first to use the API for moving cash.

## Constraints

- Fatwa DSN-MUI 02/DSN-MUI/IV/2000 on tabungan. Each tenant's DPS decides.
- ADR 0003, 0004, 0007, 0008, 0011 and 0013.
- Customer data never appears in URLs, application logs or error messages.
- No real customer before DTTOT and DPPSPM screening exists (#35).
- Out of scope, each needing its own issue: cash at the counter (`teller`), tabungan mudharabah and bagi hasil, bonus wadiah and its PPh, monthly fees, closing, holds and blocks, dormant accounts, passbooks, joint accounts, and importing accounts from an old core.
- security-reviewer must PASS.

## Open questions

- How is a DPS approval recorded: by the DPS in the system, or by HQ from a signed opinion?
- Who approves an account for a high-risk customer?
- What happens when a deposit is reversed after the customer has withdrawn the money?
- May an account number stand in a browser address, as a CIF number may?
- Which parts get screens now?
