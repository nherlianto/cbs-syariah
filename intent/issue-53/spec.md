# Spec: Tabungan wadiah: products, opening accounts, balances and movements

From: intent.md (issue #53).

The requirements follow the decisions recorded under Areas of concern.

Terms used below, beyond `GLOSSARY.md`:

- **Movement** (mutasi): one change of a tabungan's balance, made by one journal.
- **Product version**: the terms of a product from one DPS approval until the next.
- **Ledger product**: the code `TABUNGAN_WADIAH`, which selects journal templates and the control account. Every wadiah product of a tenant posts under it.

## Requirements

**Products**

- **R1.** A tenant can have several tabungan wadiah products. Each has a code and a name, and a version holds its minimum first deposit, its minimum balance (either may be 0) and the fatwa it relies on. No field for a bonus or a rate exists. (Criteria 1, 8)
- **R2.** `POST /api/tabungan/products` asks for a new product or a new version of one, and returns 202 with an Approval Request id. Only HQ may ask. The request must cite the fatwa and the number and date of the DPS opinion. Otherwise 400. (Criterion 1)
- **R3.** Only a staff member with the DPS role may approve it, and never its maker (C2). Approving records the DPS approval and activates the version, in one transaction. No version exists without its DPS approval, which the database enforces. (Criterion 1)
- **R4.** The application cannot change or delete a product version or a DPS approval. An account keeps the version it was opened under, and a new version applies only to accounts opened after it. (Criterion 1)

**Opening**

- **R5.** TELLER and BACKOFFICE can ask to open an account for a customer of their own branch, individual or entity. `POST /api/tabungan` takes the CIF number and the product code and returns 202 with an Approval Request id. A CIF that does not exist, or belongs to another branch, gets 404. An unknown product gets 400. (Criteria 2, 3)
- **R6.** The maker must confirm that the customer has signed the wadiah akad and was told that any bonus is voluntary and not promised. Otherwise 400. The account keeps that confirmation. (Criterion 8, fatwa 02/DSN-MUI/IV/2000)
- **R7.** SUPERVISOR of the branch, or HQ, approves. When the customer's risk level is HIGH, only HQ may (C3). The maker never does. (Criterion 2)
- **R8.** Approving creates the account with the current business date as its opening date, a balance of 0, and the customer's home branch as its branch. CIF, product version and branch never change. (Criterion 2)
- **R9.** Approving checks again that the customer exists. If a newer product version has been activated since the request, or the customer became HIGH risk and a SUPERVISOR is approving, it gets 409 and the request stays Pending. (Criterion 2)
- **R10.** An account number has 12 digits: a sequence within the tenant and a last digit that detects one mistyped digit. It is never reused, and its length tells it from a CIF number. (Criterion 2)
- **R11.** A customer can have several accounts, also of one product. Only one request per customer and product can be Pending. A second gets 409. (Criterion 2)

**Moving cash**

- **R12.** The module's public API deposits cash into and withdraws cash from an account. The caller gives the account number, a positive amount, the branch where the cash moved, and an idempotency key. The movement, the new balance and the journal commit together. The journal uses the existing transaction types `TABUNGAN_CASH_DEPOSIT` and `TABUNGAN_CASH_WITHDRAWAL`. The customer's line falls in the account's branch and the cash line in the cash branch. (Criterion 4)
- **R13.** The first deposit must reach the product's minimum first deposit. A withdrawal must leave at least the minimum balance. A refusal has a fixed code and changes nothing. (Criteria 4, 5)
- **R14.** Repeating a call with its idempotency key returns the first result and changes nothing, even when the balance would no longer allow it. Using the key for anything else is refused. (Criterion 4)
- **R15.** Two movements of one account at the same time are applied one after the other, so the balance never goes below the minimum. The database itself refuses a balance below 0. (Criterion 5)
- **R16.** While EOD runs, movements are refused, and the caller can tell this from other refusals. (ADR 0013)
- **R17.** A movement keeps its business date, time, amount, balance afterwards, journal number and who made it. The application cannot change or delete one. The balance on any past business date follows from them, which bonus wadiah will need. (Criterion 3)

**EOD and reversals**

- **R18.** The module reports the total balance per branch to EOD, as of the moment EOD asks, on the credit side. EOD completes when it equals the control account. (Criterion 6)
- **R19.** Reversing a journal adds an opposite movement, on the reversal's business date, that refers to the original. It may leave less than the minimum balance, because it corrects a mistake. A reversal that would make the balance negative is refused with its own code, and nothing is reversed (C4). (Criterion 7)
- **R20.** A movement is undone at most once. Reversing a journal for which the module has no movement changes no balance. (Criterion 7, ADR 0013)

**Viewing**

- **R21.** TELLER, BACKOFFICE and SUPERVISOR see the accounts of their own branch, and HQ those of every branch. An account of another branch gets 404, as if it did not exist. ACCOUNTING, DPS and the platform operator get 403. (Criterion 3)
- **R22.** Staff can list a customer's accounts with their balances, and open one with its product terms, balance and movements, newest first, in pages, by business-date range. (Criterion 3)

**Screens**

- **R23.** The customer's record lists their accounts and, for TELLER and BACKOFFICE, offers to open one. The opening form shows the product's minimums, states that a bonus is voluntary and not promised, and carries the confirmation of R6, never ticked in advance. When sent, it says that the account does not exist yet, and who can approve. (Criteria 3, 8)
- **R24.** An account screen shows R22. It has no button for cash. (Criterion 3)
- **R25.** The inbox shows the new kinds in Bahasa Indonesia: a product request with the version in force beside the one asked for, and an opening with the customer's name, CIF number, risk level and product. DPS gets the list of requests to check, which it does not have today. Every new `code` has its text. (Criteria 1, 2)

**Audit, isolation and tests**

- **R26.** These are audited: a product version activated, an account opened, each deposit and withdrawal, each list and view. Approvals carry the request id. A reversal is covered by the ledger's `JOURNAL_REVERSED`, and its movement leads to the journal. (Criterion 9)
- **R27.** Tenant B can neither see, open, move nor approve anything of tenant A. Each tenant has its own number sequence. With no tenant, `IllegalStateException`. (Criterion 10)
- **R28.** Each requirement has a test that fails without it, including cross-tenant, cross-branch and simultaneous cases. A jqwik test applies random deposits, withdrawals and reversals across branches, and checks that no balance is negative, that each equals the sum of its movements, and that the totals equal the control account. An EOD scenario over three business dates covers movements, a reversal of an earlier date's deposit, and a completed run each day. The complete path (product, DPS approval, opening, approval, viewing) is run in a real browser. (Criterion 10)

## Design

### Modules

| Module | Owns | Depends on |
|---|---|---|
| `deposit` | Products, accounts, movements, and the approval handlers for them | `customer`, `ledger`, `approval`, `shariagovernance`, `businessdate`, `audit`, `security` |
| `shariagovernance` | DPS approvals, for any product or parameter. First code in this module | `businessdate`, `audit`, `security` |

`deposit` is named in `CLAUDE.md` for all three funding products. This issue builds only wadiah. Mudharabah will add its own akad and terms beside it, so nothing here pretends to be general.

### Public APIs

| API | Purpose |
|---|---|
| `deposit`: deposit and withdraw cash | R12 to R16, for `teller`. It applies the rules of the account. The caller checks what its staff may do: role, limits, and the approval of over-limit cash |
| `shariagovernance`: record and find a DPS approval | Recording runs in the transaction of the approval that it belongs to |
| `deposit`: `SubledgerTotals` and `SubledgerReversal` for `TABUNGAN_WADIAH` | R18 to R20 |

A transfer or a murabahah instalment will need other transaction types. They add them with their own issues.

### Order of locks

A movement locks its account first and the tenant's journal counter last, as ADR 0013 asks of every posting. It looks for the idempotency key after it holds the account and before it checks the balance, which is what makes R14 hold.

### Approval Requests

| Kind | Maker | Checker | Branch | Subject |
|---|---|---|---|---|
| `TABUNGAN_PRODUCT` | HQ | DPS | none | product code |
| `TABUNGAN_OPEN` | TELLER, BACKOFFICE | SUPERVISOR, HQ | the customer's | CIF number and product code |
| `TABUNGAN_OPEN_HIGH_RISK` | TELLER, BACKOFFICE | HQ | the customer's | the same |

The module chooses between the last two from the risk level, never the caller. Who may check depends only on the kind (ADR 0011).

### Tables

One migration, the next free version (V15 today). Each table has `tenant_id` first in its keys and forced row-level security.

| Table | Key | Holds | Application role may |
|---|---|---|---|
| `dps_approval` | id | subject, fatwa, opinion number and date, DPS member, business date, Approval Request id | read, insert |
| `tabungan_product_version` | product code, version | name, akad (only WADIAH), R1's minimums, its DPS approval (required) | read, insert |
| `tabungan_account` | account number | CIF number, product version, branch, opening date, balance `NUMERIC(19,2)` not below 0, confirmation, who asked and who approved | read, insert, update of the balance only |
| `tabungan_movement` | account number, sequence | R17, the idempotency key (unique), and the movement it undoes (unique) | read, insert |
| `tabungan_counter` | tenant only | the last account number given | read, insert, update |

### Endpoints

| Request | Result |
|---|---|
| `POST /api/tabungan/products` | 202; 400, 403 or 409. HQ |
| `GET /api/tabungan/products` | the version in force of each product; 403. Staff who may open or view accounts, and DPS |
| `POST /api/tabungan` | 202; 400, 403, 404 or 409 |
| `GET /api/tabungan?cifNumber=` | that customer's accounts; 403 or 404 |
| `GET /api/tabungan/{accountNumber}?from&to&page&size` | R22, `size` 20 by default and 100 at most; 400, 403 or 404 |

Errors are problem details with a `code`. Amounts are text. Approving uses `/api/approvals`.

### Dev and test data

The dev tenants get one synthetic product with a synthetic DPS approval, marked as such like the synthetic chart of accounts, and a login with the DPS role each (`bprsa.dps1`, `bprsb.dps1`). Real tenants get no product: their HQ and DPS set it up. The ledger's dev templates and control account for `TABUNGAN_WADIAH` exist already.

### Documents to change in the build

- **`GLOSSARY.md`**: Movement, and Product Version.
- **`CLAUDE.md`**: the dev logins, how a product gets its DPS approval, and that an account number may stand in an address (C5).
- **ADR 0011**: DPS as a checker. No new ADR.

## How each constraint is met

| Constraint | Met by |
|---|---|
| Every row has a tenant | The tables above; R27 |
| Every transaction is tenant-scoped; no tenant is an error | R27. No endpoint or API takes a tenant |
| Configuration is per tenant | Products and DPS approvals belong to one tenant |
| Isolation is tested | R27, R28 |
| Atomic posting | R12, R19 |
| Append-only | R17, R19. The ledger is unchanged |
| Balanced, templated | R12: the ledger's posting API, with roles and no GL account in code |
| Money | `Money` and `NUMERIC(19,2)`. Amounts are only added and subtracted, never rounded |
| Business date | R8, R17, R19 |
| Wadiah has a bonus, never interest or a rate shown in advance | R1, R6, R23 |
| DPS approval citing its fatwa | R2, R3 |
| Monthly fees apply to wadiah accounts | Not charged yet; see Out of scope |
| Maker-checker | R2, R3, R5, R7 |
| Every action is audited | R26 |
| Staff see only their own branch | R5, R21 |
| Platform operator never sees customer data | R21 |
| Customer data stays in Indonesia | No outside service. Logs and errors hold no name, balance or amount. C5 covers account numbers |
| Screens in Bahasa Indonesia, no customer data in storage or console | R23 to R25 |
| Golden tests | Nothing is calculated, so no signed-off figure is needed |

## Out of scope

**Needed before a real customer has an account:**

- Cash at the counter (`teller`). Until then no staff member can put money into an account, and only tests use R12.
- DTTOT and DPPSPM screening, copies of the KTP and signature, and retention, as #35 already lists.
- Closing an account, and holds and blocks.

**Later, each in its own issue:**

- Bonus wadiah and its PPh. They need golden figures signed off by the sharia and accounting expert.
- Monthly fees.
- Dormant accounts. POJK 24/2025 on account management is titled for bank umum, so compliance has to say which rule a BPRS follows.
- Passbooks, joint accounts, standing instructions, zakat deductions, and moving an account to another branch or product version.
- Withdrawing a product from sale, and a screen for setting products up. Until then HQ asks through the API.
- Importing accounts from an old core (`migration`).

## Sources

- Fatwa DSN-MUI 02/DSN-MUI/IV/2000, provisions on tabungan wadiah: it is a safekeeping deposit, it can be taken at any time or as agreed, and no return is stipulated except a voluntary gift from the bank. Read from a [copy outside DSN-MUI](https://tafsirq.com/id/fatwa/dsn-mui/tabungan), so the DPS should check it against the original.
- POJK 25/2024, Pasal 20: the DPS gives sharia opinions on the activities of a BPRS. No article was found that says how a product opinion is recorded.
- The AB NG manual, Modul CASA V1.2, for what an account holds. Its base rate and spread rate are left out on purpose.

## Dependencies

#5, #19, #20, #21, #35, #39 and #42 are on `main`.

## Areas of concern

C1. **How much of tabungan wadiah comes now.** No document says which parts make a first version.
- Option A (recommended): products, opening, balance and movements, with screens for opening and viewing. Closing and blocking follow once teller can move cash, because closing pays out the balance.
- Option B: also closing, holds and blocks now. The product is more complete, but the change to review is much larger, and closing could only handle empty accounts.
- Option C: the same as A without screens. It is a smaller review, but nobody can use it from the browser.

Owner: product
Decision: Option A (2027-01-02).

C2. **How a DPS approval gets into the system.** A product may be used only after the DPS approves it. The DPS role exists, but no function uses it yet.
- Option A (recommended): HQ enters the product with the number and date of the signed opinion, and a DPS member logs in and approves it. The system then proves that the DPS itself decided. Each BPRS needs at least one DPS member with a login.
- Option B: HQ enters the opinion, and a second HQ staff member approves. DPS members need no login, but the system only holds HQ's word that the DPS agreed.

Owner: sharia (DPS)
Decision: Option A (2027-01-02).

C3. **Who approves an account for a high-risk customer.** HQ already approves every customer at HIGH when the CIF is registered or changed (#35, C4). Nothing says whether that covers their accounts.
- Option A (recommended): HQ approves each account of a HIGH customer, and a SUPERVISOR or HQ the others. It follows the rule for the CIF, and looks again when the customer takes a product.
- Option B: a SUPERVISOR may approve all accounts. It is faster for the branch, and relies on HQ's earlier approval of the customer.

Owner: compliance
Decision: Option A (2027-01-02).

C4. **Reversing a deposit that the customer has already withdrawn.** Say a teller books Rp 1,000,000 instead of Rp 100,000, and the customer withdraws Rp 500,000. Undoing the deposit would leave the account at minus Rp 500,000.
- Option A (recommended): refuse the reversal, and nothing changes. The bank first settles with the customer, who pays the money back in, and then reverses. A wadiah balance stays what the bank holds for the customer and never turns into a debt.
- Option B: allow a negative balance. The ledger is corrected at once, but the customer then owes the bank under no akad, and accounting needs a treatment for it that is not in the repository.

Owner: accounting
Decision: Option A (2027-01-02).

C5. **Whether an account number may stand in an address.** Customer data never goes into a URL, and a CIF number is the only exception. Addresses end up in the browser's history and in server logs.
- Option A (recommended): allow it, as for a CIF number. Alone it says nothing about the person, and opening it needs a login, the right branch and is audited.
- Option B: keep it out. Accounts are then opened by CIF number and a position in the customer's list. It reveals less, but staff cannot open or share the address of one account by its number.

Owner: security
Decision: Option A (2027-01-02).
