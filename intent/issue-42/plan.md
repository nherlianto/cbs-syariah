# Plan: Customer records (CIF) for entities (badan usaha)

From: intent.md and spec.md (issue #42). C1 to C5 are all decided as option A.

Backend paths are under `backend/src/main/java/id/cbs/syariah/customer/`, screens under `frontend/src/`. Only the `customer` module and the frontend change.

## Files that change

### Database

`V<next>__customer_entity.sql` (V12 if nothing else lands first):

- `customer`: `customer_type` also allows `ENTITY`. The columns that only individuals have lose `not null`, and one named check demands them all for an individual and none for an entity. The shared columns are name, address, current address (an entity's business address), phone, email, source of funds, purpose and the timestamps. The check on source of funds allows each type its own list. An index on the name without capitals, spaces and punctuation serves the search for duplicates.
- `customer_entity`: legal form, NPWP, establishment, registration number, latest amendment, line of business, activities, date of the statement on beneficial owners (R9). Unique key `customer_entity_npwp_key` on tenant and NPWP. It carries the type `ENTITY` in its foreign key to `customer`, so that it can never belong to an individual.
- `customer_entity_licence`, `_owner`, `_person`: key tenant, CIF number and sequence, with a foreign key to `customer_entity`. NIK is unique per entity in `_person`. Checks repeat the rules within one row: a role's fields are all there or all missing, and a PEP who is a beneficial owner is HIGH.
- `customer_risk_level` does not change. For an entity, `pep_status` is PEP when anyone is a PEP, else FAMILY_OR_ASSOCIATE when anyone is that, else NONE.
- Row-level security forced on each new table. Grants as in the spec: on `customer_entity` no delete, and no update of the CIF number.

### Backend: new files

| File | What it does |
|---|---|
| `EntityData.java`, with `Licence`, `Owner`, `Person` and the parts `Management`, `Representative`, `BeneficialOwner` | What is held, with the constraints on single fields. A person has each part or not, so one person is entered once (R4). Like `CustomerData`, text is cleaned and nothing is printed |
| `LegalForm`, `LicenceType`, `OwnerType`, `AuthorityBasis`, `OwnershipBasis`, `EntitySourceOfFunds`, `CustomerType` | Enums. `LegalForm` says whether owners and a registration number are required |
| `EntityRules.java` | Rules across fields: R3 to R9, R14, R15. Errors name the place, such as `people[1].birthDate` |
| `EntityValues.java` | Values for Approval Requests and audit records, and back. What is asked for also holds `entityOwnersAbove25`, for the warning of R8 |
| `EntitySubmission.java`, `EntityController.java` | `POST /api/customers/entities`, `PUT /api/customers/entities/{cifNumber}` |
| `EntityChangeRequests.java`, `EntityRegister.java` | Asking and applying, as `CustomerChangeRequests` and `CustomerRegister` do for individuals |
| `JooqEntities.java` | The four entity tables. An update replaces the lists |
| `Cif.java`, `Entity.java` | A record of either type, as an answer and for the public API |
| `CustomerRequests.java` | What asking for a change has in common for both types, taken out of `CustomerChangeRequests` |

### Backend: existing files

| File | Change |
|---|---|
| `JooqCustomers.java` | `find` and `update` are limited to individuals, so an entity gets 404 on their address (R18). The lock, the number sequence, the branch rule and `addRiskLevel` are shared with `JooqEntities`. Search covers both types (R20) |
| `CustomerRegister.java` | `view` and the public `find` return either type (R21, R24) |
| `CustomerKind.java`, `CustomerConfig.java`, `CustomerApprovalHandler.java` | Four kinds more |
| `CustomerExistsException.java`, `CustomerErrorHandler.java` | `NPWP_TAKEN`. The handler also covers `EntityController` |
| `CustomerController.java`, `CustomerSearch.java`, `CustomerPage.java`, `CustomerSummary.java` | NPWP as a criterion, the type in every answer, entity fields in a row |

`GET /api/customers/{cifNumber}` answers with `customerType`, `cifNumber`, `homeBranchCode`, and then `customer` for an individual, as today, or `entity`.

### Frontend

| File | Change |
|---|---|
| `customer/entity/` (new): `types.ts`, `labels.ts`, `rules.ts`, `formValues.ts`, `EntityForm.tsx`, `PeopleFields.tsx`, `RegisterEntityPage.tsx` | The entity form, in Indonesian. Licences, owners and people are lists. Each person has three ticks (pengurus, wakil, pemilik manfaat), which show the fields they need |
| `customer/CustomerEditor.tsx`, `markRefused.ts` | What depends on the kind of customer (form, conversion, fields of identity, texts) comes in from outside. Sending, duplicates and the leave question stay shared. Refused fields can lie inside a list |
| `customer/DuplicatePanel.tsx`, `api/messages.ts` | Texts for an entity, and for `NPWP_TAKEN` |
| `customer/SearchPage.tsx`, `search.ts`, `types.ts` | NPWP field; columns for the type and for NIK or NPWP |
| `customer/CustomerPage.tsx`, `ChangePage.tsx` | Show or edit what the record's type asks for |
| `customer/editorKind.ts`, `individual.ts`, `entity/entity.ts`, `fields.tsx`, `Registration.tsx` (new) | What differs between the two types for the editor, and the parts of a form and of a registration that they share |
| `values.ts` | Compares two versions section by section, for the inbox and for the list of changes before sending |
| `Screens.tsx` | `/customers/entities/new`, with the menu "Daftarkan badan usaha" |
| `approval/kinds.ts`, `ApprovalDetail.tsx`, `correction.ts` | The four kinds, the warnings of R26, and correcting a refused registration. Sections get a key, and one that is there only before is shown as removed |

### Other files

- `GLOSSARY.md`: Entity, Beneficial Owner, Representative, NPWP, NIB.

## How the harder parts work

- **One lock for both types.** Applying a change to an entity takes the tenant's `customer_counter` lock, as for individuals. So numbers stay in one sequence, and two approvals cannot miss each other's NPWP or name. The unique key covers any write that forgets the lock.
- **The subject of a registration** is `NPWP-` and the number. It allows one Pending registration per NPWP, and can never equal a NIK. Like a NIK, it is never shown.
- **More than 25%.** Percentages have two decimals. Exactly 25 does not count, 25.01 does. The total must be from 99.90 to 100.10, for shares such as three times 33.33. An owner who is a person is matched to the beneficial owners by NIK.
- **POSITION** is refused when anyone is a beneficial owner by OWNERSHIP or CONTROL, or when a listed person owns more than 25%.
- **Has the record changed?** Lists keep the order they were entered in, and are read back by sequence, so that "before" can be compared as a whole, as for individuals.
- **People in a change** are matched by NIK when before and after are compared. A corrected NIK therefore shows as one person removed and one added, which is what the checker should look at.
- **NIK in the page.** A list of people uses the NIK only to match in memory. It is shown where the spec shows it, and is not in an address.

## Built differently

Found while building, and not in the sections above:

- **No update on the lists.** The application role may select, insert and delete on `_licence`, `_owner` and `_person`, and not update, which is less than the spec allows. An approved change replaces them.
- **Rules added.** An owner's number is listed once, whatever their type, because two small shares would hide a large one. Dates lie between 1800 and the business date. A name and a licence number hold a letter or a digit, because duplicates are found by those alone.
- **A share is typed with the person.** In the form, someone among the people gets their percentage there, so that they are not typed again as an owner (R25). "Pemilik lain" holds the other owners. What is sent still has one list of owners.
- **Rules about several people stay on the server.** The form checks each field. The total, the 25% rule and the three roles are refused by the server and marked at the field or the list.
- **Two columns.** Search shows NIK and NPWP in separate columns, so the existing tests keep their headers.
- **Commits.** Steps 3 to 5 share `JooqCustomers` and `CustomerRegister`, and steps 6 and 7 share the form that a correction opens, so each group is one commit.

## Order of work

Write each step's tests first and see them fail. Each step is one commit that builds and passes its own tests.

1. **Tables** (R10, R19, R27). The existing customer tests pass without a change.
2. **Data and rules**, without the database (R2 to R9, R14, R15).
3. **Registering**: request, approval, duplicates, lock (R1, R10 to R13, R16).
4. **Changing** (R17 to R19).
5. **Searching, viewing and the public API** (R20 to R24).
6. **Screens: search, record and inbox** (R26), so that an entity can be read and decided before it can be entered.
7. **Screens: the form**, for registering, changing and correcting (R25).
8. **Glossary.**

Then `./gradlew build`, `npm test`, `npm run lint` and `npm run build`, and the complete path in Chromium against the running application: register, approve, find, view and change an entity, and the same for an individual. Names and numbers are invented, and screenshots go in the PR. Last, spec-reviewer, security-reviewer and test-reviewer on the whole change. security-reviewer must PASS.

## Risks

- **Step 1 is the riskiest.** It loosens `not null` on a table that is in use. The new check must demand every column it loosens. A test removes each column in turn from an individual, and expects a refusal.
- **Step 5 touches the query behind every search.** The branch and tenant conditions stay as they are, and the tests for other branches and tenants are repeated with entities.
- **The form is long.** A PT with three directors and two owners needs about 80 fields. Typing each person once helps, but a form is still lost after 15 idle minutes (#39, C3). If staff find that a problem, drafts need their own issue.
- **Beneficial owners rest on what the maker enters** (C2). The system catches a listed owner with more than 25%, not someone hidden behind another entity. The checker is warned.
- **The change is large**, because the screens are included (C5). The steps are separate commits, so that they can be reviewed one at a time.
- **Alternatives not taken.** A separate CIF table for entities: two places to look for every module that needs a customer. The lists as JSON in one column: the database could not check them, and screening against DTTOT will need to search people by name and NIK.

## Proof

Backend tests are in `backend/src/test/java/id/cbs/syariah/customer/`, frontend tests beside their screens.

| Requirement | Test that proves it |
|---|---|
| R1 | `EntityApiIntegrationTests`: no CIF before approval or after a rejection; numbers run on across both types |
| R2 | `EntityApiIntegrationTests`: each required field missing and each malformed one, also inside lists, is named; the value is in neither answer nor log; greatest lengths |
| R3 | `EntityRulesTests`: each legal form; establishment on, before and after the business date |
| R4 | `EntityRulesTests`: each role missing; one person in all three; a NIK twice |
| R5 | `EntityRulesTests`: 17 today and one day short, for management, representative and beneficial owner |
| R6 | `EntityRulesTests`: by position without management; power of attorney without number or date |
| R7 | `EntityRulesTests`: each basis; POSITION beside another basis, or without management; CONTROL without a description |
| R8 | `EntityRulesTests`: 25, 25.01; totals at both edges; owners required or refused by legal form. `EntityApiIntegrationTests`: the checker sees an entity above 25% |
| R9 | `EntityRulesTests`: no date, and a date after the business date |
| R10 | `EntityApiIntegrationTests`: taken NPWP, one Pending, two at once, two tenants. `EntityTableTests`: the unique key |
| R11 | `EntityApiIntegrationTests`: same name in other capitals, spaces and punctuation; same licence number; naming them; one that appears before approval |
| R12 | `EntityAccessTests`: only number and branch, and the audit record although refused |
| R13 | `EntityAccessTests`: a director who is a customer of another branch changes nothing in the answer |
| R14 | `EntityRulesTests`: below, at and above the highest beneficial owner. `EntityApiIntegrationTests`: every level kept |
| R15 | `EntityRulesTests`: PEP and family, in each role |
| R16 | `EntityAccessTests`: SUPERVISOR refused when HIGH before or after |
| R17 | `EntityApiIntegrationTests`: change of data and of each list; changed since; NPWP taken since; one Pending change |
| R18 | `EntityAccessTests`: 404 both ways |
| R19 | `EntityTableTests`: what the application role may not do. `EntityApiIntegrationTests`: a removed person is in the audit record |
| R20 | `EntityApiIntegrationTests`: each criterion, both types under one name, masked NPWP, paging |
| R21, R28 | `CustomerApiIntegrationTests` and the other existing customer tests, with the type as the only addition. `EntityApiIntegrationTests`: the whole record comes back |
| R22 | `EntityAccessTests`: each role, another branch, the platform operator |
| R23 | `EntityApiIntegrationTests`: each action with its values and a shortened NPWP |
| R24 | `EntityApiIntegrationTests`: the type, and nobody's name |
| R25 | `RegisterEntityPage`: the exact body sent, each tick's fields, refused fields inside a list, duplicates, leaving. `ChangePage`: differences, and the editor for each type. `rules`: each edge |
| R26 | `SearchPage`: both types. `ApprovalsPage`: each warning alone and absent when not due; a person added, removed and changed |
| R27 | `EntityAccessTests`, `EntityTableTests`: tenant B neither finds, changes nor approves, and cannot read or write any of the new tables; no tenant gives `IllegalStateException` |
| R29 | The tests above, and the browser run reported in the PR |

No golden, jqwik or EOD scenario test is needed: no money moves, and nothing is calculated but the total of percentages.
