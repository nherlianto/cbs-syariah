# Spec: Customer records (CIF) for individuals

From: intent.md (issue #35).

The requirements below follow the decisions recorded under Areas of concern.

Terms used below, beyond `GLOSSARY.md`:

- **Home branch**: the branch a CIF belongs to. It is the branch of the staff member who registered it.
- **PEP**: a politically exposed person, as POJK 8/2023 defines it. Family members and close associates are treated the same way (Pasal 39).
- **Possible duplicate**: an existing CIF with the same date of birth and either the same name or the same mother's maiden name, ignoring capitals and extra spaces.

## Requirements

**Registering**

- **R1.** `POST /api/customers` creates no CIF. It makes an Approval Request and returns 202 with its id. When a checker approves, the CIF is created with the maker's branch as its home branch. (Criterion 1)
- **R2.** A CIF gets its number when it is approved: 10 digits, in sequence within the tenant, with no meaning in the digits. It never changes and is never reused. (Criterion 1)
- **R3.** A registration must carry the data in the table under Design. Anything required that is missing, or malformed, gets 400 naming the field and never its value. (Criterion 2)
- **R4.** The customer must be an Indonesian citizen aged 17 or over on the business date, acting for themselves. The maker confirms the last point explicitly. Otherwise 400 (C1). (Criterion 2)

**One CIF per person**

- **R5.** A NIK belongs to at most one CIF in a tenant. Registering one that is taken gets 409. Two registrations of one NIK at the same time cannot both succeed. The same NIK in two tenants is allowed. (Criterion 3)
- **R6.** A NIK has at most one Pending registration. A second gets 409. (Criterion 3)
- **R7.** When there are possible duplicates, the registration gets 409 and lists them. The maker can send it again, naming those CIF numbers as different people. The request then shows the checker that list. If the list has changed since, the maker gets the new one. (Criterion 4)
- **R8.** A 409 under R5 or R7 gives only the CIF number and home branch code of each existing customer, in whichever branch it is (C5). It is audited, and that record is kept although the registration was refused. (Criteria 4, 8)

**Changing**

- **R9.** `PUT /api/customers/{cifNumber}` makes an Approval Request with before and after values and returns 202. The same rules apply as for a registration, including R5 and R7 when the NIK, name, date of birth or mother's maiden name changes. The CIF number and home branch cannot change. A CIF has at most one Pending change. (Criterion 5)
- **R10.** Approving repeats every check. If the CIF no longer matches "before", the NIK has been taken, or there is a possible duplicate the maker did not name, approving gets 409 and the request stays Pending. (Criteria 3, 4, 5)
- **R11.** The application cannot delete a CIF. Earlier values stay readable in the audit log. (Criterion 5)

**Risk level**

- **R12.** Every CIF has a risk level of LOW, MEDIUM or HIGH, chosen by the maker with a reason (C4). A customer marked as a PEP, or as a PEP's family member or close associate, can only be HIGH. (Criterion 6)
- **R13.** Each level is kept with its reason, its business date, the maker and the checker. The application can add levels, never change or delete one. (Criterion 6)
- **R14.** When the level is HIGH before or after a change, or in a registration, only HQ may approve the request (C4). (Criterion 6)

**Who may do what**

- **R15.** TELLER and BACKOFFICE may register and change customers of their own branch. SUPERVISOR of the home branch, or HQ, may approve. Others get 403 (C3). (Criteria 1, 7)
- **R16.** TELLER, BACKOFFICE and SUPERVISOR can search and view customers of their own branch, and HQ those of every branch. A CIF of another branch gets 404, as if it did not exist. Staff with only ACCOUNTING or DPS get 403, and so does a platform operator. (Criterion 7)
- **R17.** An Approval Request about a customer can be listed or acted on only by staff who can access its home branch. To anyone else it is absent from lists and gets 404. This includes its maker, once moved to another branch. Staff requests behave as before. (Criterion 7)

**Searching and viewing**

- **R18.** `POST /api/customers/search` takes a CIF number, a NIK, or the first letters of a name (at least 3), optionally with a date of birth. It returns a page of CIF number, name, date of birth, home branch, risk level, and the NIK with only its last 4 digits. With no criterion it gets 400. It is a POST so that no NIK or name ends up in a URL. (Criterion 7)
- **R19.** `GET /api/customers/{cifNumber}` returns the whole record. (Criterion 7)
- **R20.** Every search and view is audited. A search record holds the criteria, with the NIK reduced to its last 4 digits, and the CIF numbers returned. A view record names the CIF. Listing Approval Requests now records the ids returned, because that list shows customer data. (Criterion 8)
- **R21.** A registration and a change are each audited with the Approval Request id, under the checker, with before and after values. (Criterion 8)

**Other modules**

- **R22.** Other modules find a CIF by number through the `customer` module's public API. It gives the number, name, home branch and risk level, and nothing more. (Criterion 9)

**Isolation and tests**

- **R23.** Tenant B can neither find, change nor approve tenant A's customers. Each tenant has its own number sequence. With no tenant, the module throws `IllegalStateException`. (Criteria 3, 10)
- **R24.** Each requirement has a test that fails without it, including the cross-tenant, cross-branch and simultaneous cases. All test customers are invented. (Criterion 10)

## Design

### Data held

| Group | Fields | Required |
|---|---|---|
| Identity | NIK (16 digits), full name as on the KTP, date and place of birth, gender, marital status, nationality (Indonesia), mother's maiden name | yes |
| | alias | no |
| Address | street, kelurahan, kecamatan, city or kabupaten, province, postal code, as on the KTP | yes |
| | the same fields for a different current address | no |
| Contact | mobile number | yes |
| | email | no |
| Work and money | occupation, source of funds, average yearly income | yes |
| | employer's name, address and phone; net worth | no |
| Relationship | purpose, confirmation of acting for themselves | yes |
| Risk | PEP status (none, PEP, family or associate), risk level, reason | yes |

Everything required comes from POJK 8/2023, Pasal 25, or serves Pasal 20 (risk level) or Pasal 36 (PEP), except the mobile number, which the branch needs to reach the customer. Alias, a different address and employer details are also in Pasal 25, to be filled in when they exist.

- Source of funds and purpose are short fixed lists with "other" and a description. Occupation is text for now: the official codes come with SLIK and OJK reporting.
- A NIK whose digits don't match the date of birth or gender is accepted, and the request shows the mismatch to the checker. Such NIKs exist, so refusing them would turn real customers away.
- AB NG also records religion, education, hobbies and VIP status. They are left out: no rule here needs them, and UU 27/2022 limits collection to what has a purpose.

### `customer` module

It depends on `approval`, `audit`, `eod`, `security` and `shared`. Its public API is `Customers` (R22). Everything else is internal.

It registers four kinds of Approval Request, because who may check depends on the kind (ADR 0011):

| Kind | Checker |
|---|---|
| `CUSTOMER_CREATE`, `CUSTOMER_UPDATE` | SUPERVISOR of the home branch, or HQ |
| `CUSTOMER_CREATE_HIGH_RISK`, `CUSTOMER_UPDATE_HIGH_RISK` | HQ |

The module chooses the kind from the risk level, never the caller. The subject is the NIK for a registration and the CIF number for a change.

### Change to the `approval` module

A request can carry a branch, set by the owning module when it is made. The approval module then applies R17 itself, in the database query for lists and before any decision, so a handler cannot forget it. A request without a branch, such as the staff kinds, behaves as it does today. ADR 0011 foresaw this extension.

### Tables

One migration, with the next free version. All have `tenant_id` first in their keys and forced row-level security.

| Table | Key | Holds | Application role may |
|---|---|---|---|
| `customer` | CIF number; NIK unique | the data above except the risk level, home branch, when created and last changed | read, insert, update except number and home branch |
| `customer_risk_level` | CIF number, sequence | R13 | read, insert |
| `customer_counter` | tenant only | the last CIF number given | read, insert, update |
| `approval_request` | unchanged | gains a branch, empty for existing rows and never changed afterwards | as today |

`customer` records that it holds individuals, so entities can be added without changing existing rows.

### Endpoints

| Request | Result |
|---|---|
| `POST /api/customers` | 202 with `approvalRequestId`; 400, 403 or 409 |
| `PUT /api/customers/{cifNumber}` | 202 with `approvalRequestId`; 400, 403, 404 or 409 |
| `POST /api/customers/search` | a page; `size` is 20 by default and 100 at most; 400 or 403 |
| `GET /api/customers/{cifNumber}` | the record; 403 or 404 |

Approving, rejecting and withdrawing use `/api/approvals`, as for staff. Errors are problem details, as elsewhere.

### Audit actions

`CUSTOMER_CREATED`, `_UPDATED`, `_SEARCHED`, `_VIEWED` and `_DUPLICATE_FOUND`.

### Documents to change in the build

- **ADR 0011**: requests limited to a branch, and who sees them.
- **`CLAUDE.md`**: how a module sets a request's branch.
- **`GLOSSARY.md`**: Home Branch, Risk Level and PEP.

## How each constraint is met

| Constraint | Met by |
|---|---|
| Every row has a tenant | The tables above; R23 |
| Every transaction is tenant-scoped | The tenant comes from the caller's token. No endpoint takes one |
| No tenant is an error | R23 |
| Isolation is tested | R23, R24 |
| Business date | Age (R4) and risk history (R13) use it. Wall-clock times are only recorded |
| Money | Income and net worth use `Money` and `NUMERIC(19,2)` |
| Customer data stays in Indonesia | Stored only in the database. Never in logs, URLs or error messages (R3, R18). No outside service is called |
| Every action is audited | R8, R20, R21 |
| Staff see only their own branch | R16, R17. R8 is the one exception, as decided in C5 |
| Platform operator never sees customer data | R16 |
| Maker-checker | R1, R9. `CLAUDE.md` does not list customer data among the sensitive actions, but the AB NG manual has every CIF change authorised by a second person |
| POJK 8/2023 | Pasal 20: R12, R13. Pasal 25: R3. Pasal 35 to 39: R12, R14. What is still missing is listed below |
| Ledger invariants, sharia rules, golden tests | Not touched: no money moves and nothing is calculated |

## Out of scope

**Needed before a real customer is registered**, each in its own issue:

- Screening against DTTOT and DPPSPM (Pasal 49 and 53). `GLOSSARY.md` says every CIF is screened, and the next issue should do it.
- A copy of the KTP and a signature specimen (Pasal 26). This needs file storage.
- Retention: records are kept at least 5 years after the relationship ends (Pasal 63). Requests that were rejected also hold personal data, and nothing removes them yet.

**Later:**

- What C1 leaves out. Registrations for those people are refused, not half-recorded.
- Checking a NIK with Dukcapil, walk-in customers, an internal blacklist, customer relationships, moving a CIF to another branch, closing a CIF, and periodic review of customer data.
- Importing customers from an old core (`migration` module).

## Areas of concern

C1. **Which customers come first.** A CIF can be an individual or an entity. Entities need licences, directors and beneficial owners. Minors need a guardian, and foreigners have no NIK.
- Option A (recommended): adult Indonesian citizens acting for themselves. Entities and beneficial owners follow in the next CIF issue, then minors and foreigners. This is enough to start on tabungan.
- Option B: individuals and entities together, with beneficial owners. Tabungan starts later, and the change to review is about twice as large.

Owner: product
Decision: Option A (2027-01-02).

C2. **Back-office screens.** The application has a login and a home page, and no screens for any banking function. Staff changes and approvals are also API only.
- Option A (recommended): API only here, then a separate issue for the first screens: customer registration, search, and the approval inbox. Each part gets its own review.
- Option B: include those screens in this issue. There is something to show sooner, but one larger change to review.

Owner: product
Decision: Option A (2027-01-02).

C3. **Who registers and who approves.** No document says which roles handle customer data, and there is no customer service role.
- Option A (recommended): TELLER and BACKOFFICE register and change. SUPERVISOR of the same branch, or HQ, approves.
- Option B: also let SUPERVISOR register. That helps a small branch, but where there is only one supervisor, HQ must approve what they enter.

Owner: security
Decision: Option A (2027-01-02).

C4. **Risk level.** POJK 8/2023 requires customers to be grouped by risk and makes a PEP high risk. For a foreign PEP, and a domestic one with higher risk, a senior officer must approve the relationship. It does not say how to score the other factors, and the bank's own criteria are not in the repository.
- Option A (recommended): the maker chooses the level and gives a reason, and the checker confirms it. A PEP is always HIGH. HQ acts as the senior officer and approves every HIGH customer.
- Option B: the system scores the level from occupation, location, business and so on. It is more consistent, but each BPRS must first supply its scoring table.

Owner: compliance
Decision: Option A (2027-01-02).

C5. **A person who is already a customer of another branch.** There is one CIF per person, but staff see only their own branch. A refusal therefore reveals that the person banks elsewhere in the same BPRS.
- Option A (recommended): show the CIF number and home branch code, nothing else, and audit it. Staff can then contact that branch.
- Option B: say only that the registration cannot continue and HQ must be asked. It reveals less, but every such case goes to HQ.

Owner: security
Decision: Option A (2027-01-02).

C6. **Encryption of customer data.** The NIK, mother's maiden name and income are stored in `customer`, and also in the Approval Requests and audit log, which keep before and after values.
- Option A (recommended): rely on encrypted disks and backups, tenant isolation, and the audit log. Disk encryption becomes a deployment requirement.
- Option B: also encrypt those fields inside the application, in all three places. It protects against someone who can read the database directly, but needs key management, and a NIK could only be searched in full.

Owner: security
Decision: Option A (2027-01-02).
