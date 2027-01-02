# Spec: Customer records (CIF) for entities (badan usaha)

From: intent.md (issue #42).

The requirements follow the decisions recorded under Areas of concern. "As #35" means the rule in `intent/issue-35/spec.md` applies unchanged.

Terms used below, beyond `GLOSSARY.md`:

- **Entity**: a customer that is an organisation, not a person. POJK 8/2023 calls it a korporasi.
- **Beneficial owner** (pemilik manfaat): the person who in the end owns, controls or benefits from an entity. Always a person, never another entity.
- **Representative**: a person who may act for the entity towards the bank.
- **Possible duplicate**: an existing entity with the same name or the same licence number, ignoring capitals, spaces and punctuation. The legal form is not part of the name.

## Requirements

**Registering**

- **R1.** `POST /api/customers/entities` creates no CIF. It makes an Approval Request and returns 202 with its id. When a checker approves, the CIF is created with the maker's branch as its home branch, and the next number of the same sequence as individuals. (Criterion 1)
- **R2.** A registration must carry the data under Design. Anything required that is missing, or malformed, gets 400 naming the field, and the person's place in the list where it is about a person, never the value. (Criterion 2)
- **R3.** The entity must have one of the legal forms in C1 and be established in Indonesia, on or before the business date. (Criterion 2)

**People**

- **R4.** An entity has at least one member of management, one representative and one beneficial owner. One person can be all three and is entered once. No NIK appears twice. (Criterion 3)
- **R5.** Everyone recorded is an Indonesian citizen with a NIK. Management and representatives are 17 or over on the business date. A beneficial owner can be younger. (Criterion 3)
- **R6.** A representative acts either by position, and is then also in management, or by power of attorney, with its number and date. (Criterion 3)
- **R7.** Each beneficial owner has a basis: OWNERSHIP, CONTROL or POSITION. POSITION is for a member of management, and only when nobody qualifies by the other two. CONTROL needs a description. (Criterion 3)
- **R8.** The owners of a PT, PT Perorangan, CV or firma are listed with their percentages, which total 100 within 0.1 for rounding. A person with more than 25% must also be recorded as a beneficial owner, otherwise 400. When another entity has more than 25%, the checker sees a warning to confirm who is behind it (C2). (Criterion 3)
- **R9.** The maker confirms that the entity has stated in writing who its beneficial owners are and where their funds come from, and gives the date. Without it, 400. (Criterion 3)

**One CIF per entity**

- **R10.** An NPWP belongs to at most one entity in a tenant. Registering one that is taken gets 409. Two registrations of one NPWP at the same time cannot both succeed. Two tenants can each have it. An NPWP has at most one Pending registration. (Criterion 4)
- **R11.** Possible duplicates get 409 and are handled as #35 R7: the maker can name them as different, and the checker sees that. They are checked again at approval. (Criterion 4)
- **R12.** A 409 gives only the CIF number and home branch code of each existing customer, and is audited, as #35 R8. (Criteria 4, 8)
- **R13.** When a person recorded with an entity is, by NIK, already a customer, nobody is told and nothing is linked. (Criterion 6)

**Risk level**

- **R14.** An entity has a risk level with a reason, and a history, as #35 R12 and R13. Each beneficial owner has a level too, and the entity's cannot be lower than the highest of them. (Criterion 5)
- **R15.** Every person is marked as PEP, family or close associate of one, or neither. When anyone is a PEP, family or associate, the entity is HIGH (C4). (Criterion 5)
- **R16.** When the entity's level is HIGH before or after, only HQ may approve, as #35 R14. (Criterion 5)

**Changing**

- **R17.** `PUT /api/customers/entities/{cifNumber}` replaces the data and the people through an Approval Request with before and after values. The rules above apply again, and again at approval, as #35 R9 and R10. The CIF number, home branch and customer type cannot change. (Criterion 7)
- **R18.** Changing an entity with the address for individuals, or the reverse, gets 404. (Criteria 7, 10)
- **R19.** The application cannot delete an entity's CIF. Earlier values, including people no longer recorded, stay readable in the audit log. (Criterion 7)

**Searching, viewing and access**

- **R20.** The search takes an NPWP as a further criterion. A name finds individuals and entities. Each row says which it is. An entity's row has its legal form, and its NPWP with only the last 4 digits. A date of birth or a NIK finds only individuals. (Criterion 6)
- **R21.** `GET /api/customers/{cifNumber}` returns either kind, with its type. For an individual nothing else in the answer changes. (Criteria 6, 10)
- **R22.** Who may register, change, approve, search and view is as #35 R15 to R17. (Criterion 6)
- **R23.** Everything is audited as #35 R20 and R21. An NPWP in a search record is reduced to its last 4 digits. (Criterion 8)
- **R24.** The public API `Customers` also gives the customer type. It gives nothing about the people. (Criterion 9)

**Screens (C5)**

- **R25.** TELLER and BACKOFFICE can register and change an entity in the back office. Management, owners, representatives and beneficial owners are entered as lists, with each person typed once. The rules of #39 for forms, errors, duplicates, unsaved data and inactivity apply. (Criteria 1, 2, 3, 7)
- **R26.** Search, the record and the inbox show entities. An opened request shows every value and every person. For a change it marks people added, removed and changed. A warning stands at the top for R8, R15, named duplicates, a beneficial owner by POSITION, and a HIGH risk level. (Criteria 6, 7)

**Isolation and tests**

- **R27.** Tenant B can neither find, change nor approve tenant A's entities or see their people. With no tenant, the module throws `IllegalStateException`. (Criterion 11)
- **R28.** The existing tests for individuals pass unchanged, apart from additions. (Criterion 10)
- **R29.** Each requirement has a test that fails without it, including cross-tenant, cross-branch and simultaneous cases. All names and numbers are invented. (Criterion 11)

## Design

### Data held

**The entity**

| Group | Fields | Required |
|---|---|---|
| Identity | name without legal form, legal form, NPWP (16 digits), place and date of establishment | yes |
| Establishment document | number and date of the deed or, for a PT Perorangan, of its statement of establishment | yes |
| | number and date of the latest amendment | no |
| | Ministry of Law registration number | yes, except for a CV or firma |
| Licences | one or more: type (NIB or other, with a description), number, date | yes |
| Business | line of business, description of activities | yes |
| Address | as for individuals: the registered address | yes |
| | a different business address | no |
| Contact | phone number | yes |
| | email | no |
| Relationship | source of funds, purpose | yes |
| Owners | name, person or entity, NIK or NPWP, percentage | PT, PT Perorangan, CV, firma |
| Risk | risk level, reason | yes |

**Its people**

| Fields | Management | Representative | Beneficial owner |
|---|---|---|---|
| Full name, NIK, date of birth, PEP status | yes | yes | yes |
| Position | yes | no | no |
| Basis of authority, power of attorney (R6) | no | yes | no |
| Mobile number | no | yes | no |
| Alias, if any; place of birth, gender, marital status, KTP address, current address if different, occupation, employer if any | no | no | yes |
| Source of funds, average yearly income | no | no | yes |
| Basis of ownership (R7), risk level | no | no | yes |

- The entity's data comes from POJK 8/2023, Pasal 25 and 27 to 28, and the beneficial owner's from Pasal 33. Date of birth and NIK are kept for everyone, because names alone cannot be screened against DTTOT later. Phone numbers are there to reach the customer.
- Pasal 27 asks less of micro and small businesses. This spec asks the same of all, so that nobody has to classify the business, and one set of rules is tested.
- Source of funds is a fixed list for entities: business revenue, owners' capital, members' contributions, donations or grants, financing, other. Purpose uses the existing list.
- Line of business is text for now, as occupation is: official codes come with SLIK and OJK reporting.
- An NPWP is entered as 16 digits. An entity's older 15-digit number gets a 0 in front, and the form says so.
- A person's data belongs to the entity's CIF and is not a CIF. Linking the two would show one branch's customers to another (R13).
- A usaha dagang (UD) is not an entity: its owner registers as an individual.

### `customer` module

No new module and no new dependency. Four kinds of Approval Request are added, because the values differ from an individual's and who may check depends on the kind (ADR 0011):

| Kind | Checker |
|---|---|
| `CUSTOMER_ENTITY_CREATE`, `CUSTOMER_ENTITY_UPDATE` | SUPERVISOR of the home branch, or HQ |
| `CUSTOMER_ENTITY_CREATE_HIGH_RISK`, `CUSTOMER_ENTITY_UPDATE_HIGH_RISK` | HQ |

The subject is the NPWP for a registration, marked so that it can never equal a NIK, and the CIF number for a change. The `approval` module does not change. Changes to entities take the same lock as those to individuals.

### Tables

One migration, with the next free version. All have `tenant_id` first in their keys and forced row-level security.

| Table | Holds | Application role may |
|---|---|---|
| `customer` (existing) | keeps what both kinds share. Type `ENTITY` is allowed. Columns only individuals have become nullable, with a check that an individual still has every one it needs and an entity has none | as today |
| `customer_entity` (new) | the entity's own fields; NPWP unique per tenant | read, insert, update |
| `customer_entity_licence`, `_owner`, `_person` (new) | the lists above, keyed by CIF number | read, insert, update, delete |
| `customer_risk_level` (existing) | the entity's levels, unchanged | as today |

The lists may be deleted from because an approved change replaces them. The Approval Request and the audit log keep what was there.

### Endpoints

| Request | Result |
|---|---|
| `POST /api/customers/entities` | 202 with `approvalRequestId`; 400, 403 or 409 |
| `PUT /api/customers/entities/{cifNumber}` | 202 with `approvalRequestId`; 400, 403, 404 or 409 |
| `POST /api/customers/search` | as today, with R20 |
| `GET /api/customers/{cifNumber}` | as today, with R21 |

Refusals carry the codes that #39 adds, plus `NPWP_TAKEN`. Audit actions are those of #35.

### Documents to change in the build

- **`GLOSSARY.md`**: Entity, Beneficial Owner, Representative, NPWP, NIB.
- No ADR: this follows ADR 0004, 0008 and 0011.

## How each constraint is met

| Constraint | Met by |
|---|---|
| Every row has a tenant | The tables above; R27 |
| Every transaction is tenant-scoped | The tenant comes from the caller's token. No endpoint takes one |
| No tenant is an error | R27 |
| Isolation is tested | R27, R29 |
| Business date | Establishment and ages (R3, R5) and the risk history use it |
| Money | Yearly income uses `Money` and `NUMERIC(19,2)`. Percentages are not money and are never used to calculate any |
| Customer data stays in Indonesia | Stored only in the database. Never in logs, URLs or error messages (R2). No outside service is called |
| Every action is audited | R12, R23 |
| Staff see only their own branch | R22. R12 is the one exception, decided in #35 C5. R13 adds none |
| Platform operator never sees customer data | R22 |
| Maker-checker | R1, R16, R17 |
| POJK 8/2023 | Pasal 25, 27, 28: R2, R4, R6. Pasal 32, 33: R7, R8, R9, R14. Pasal 35 to 39: R14 to R16. What is missing is under Out of scope |
| Ledger invariants, sharia rules, golden tests | Not touched: no money moves |

The articles were read through an automated summary of the official text. Compliance should check them against the text before real customers are registered.

## Out of scope

**Needed before a real entity is registered**, each in its own issue:

- Screening against DTTOT and DPPSPM, now also for everyone recorded with an entity.
- Copies of the deed, licences, NPWP card, KTP and power of attorney, signature specimens, and financial statements (Pasal 27). This needs file storage.
- Retention, as #35.

**Later:**

- What C1 leaves out.
- Finding entities through a person's NIK, groups of related customers, and periodic review.
- Checking an NPWP, NIB or beneficial owner with the government registers.
- Individuals who act for someone else, minors, and foreigners as customers.

## Areas of concern

C1. **Which entities come first.** POJK 8/2023 has separate rules for government bodies, trusts and other arrangements. Foreign owners and directors have no NIK.
- Option A (recommended): PT, PT Perorangan, CV, firma, koperasi, yayasan, and perkumpulan that are legal entities. Everyone recorded is Indonesian. This should cover most customers of a BPRS. Groups without legal form, such as an arisan or an unregistered mosque committee, are refused for now.
- Option B: only PT, PT Perorangan and CV. It is smaller, but koperasi and yayasan, common BPRS customers, have to wait.
- Option C: A, and foreigners as owners or directors, with a passport. It adds a second kind of identity to every rule about people.

Owner: product
Decision: Option A (2027-01-02).

C2. **Who counts as a beneficial owner.** POJK 8/2023 gives no percentage. Perpres 13/2018 uses more than 25% of shares, capital or profit, and also control without ownership.
- Option A (recommended): the maker names the beneficial owners with a basis. The system requires everyone with more than 25% to be among them, and the checker is warned when another entity holds more than 25%. A member of management is named only when nobody else qualifies (Pasal 33).
- Option B: also record the owners behind each owning entity, layer by layer, and let the system work it out. It is stricter, but much more to enter, and few BPRS customers have such structures.

Owner: compliance
Decision: Option A (2027-01-02).

C3. **Entities without an NPWP.** POJK 8/2023 asks for the NPWP only where the entity must have one. The system needs one number that identifies an entity.
- Option A (recommended): the NPWP is required, and is what keeps an entity to one CIF. An entity without one must get it first.
- Option B: it is optional. An entity without one is recognised only by name and licence number, so two CIFs for one entity become possible.

Owner: compliance
Decision: Option A (2027-01-02).

C4. **Whose PEP status makes an entity high risk.** POJK 8/2023 names the customer and its beneficial owners, not directors or representatives.
- Option A (recommended): anyone recorded. A PEP who runs the entity or moves its money is a similar risk, and it is one simple rule. More entities go to HQ for approval.
- Option B: only beneficial owners, as the regulation says. Others are recorded, and the checker sees a warning.

Owner: compliance
Decision: Option A (2027-01-02).

C5. **Screens.** For individuals the API came first and the screens in a separate issue. Those screens (#39) will be in use when this is built.
- Option A (recommended): include the screens here (R25, R26). Otherwise an entity turns up in search and the inbox, where staff could neither open nor decide it properly.
- Option B: API only, then a separate issue for the screens. Each review is smaller, but entities must stay hidden from search and the inbox until then.

Owner: product
Decision: Option A (2027-01-02).
