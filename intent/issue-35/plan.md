# Plan: Customer records (CIF) for individuals

From: intent.md and spec.md (issue #35). C1 to C6 are all decided as option A.

Main paths are under `backend/src/main/java/id/cbs/syariah/`, test paths under `backend/src/test/java/id/cbs/syariah/`. There is no new dependency and no frontend change.

## Files that change

### `approval` module

Requests can be limited to a branch (R17).

| File | Change |
|---|---|
| `NewApprovalRequest.java` | Gains `branchCode`: the branch whose staff may see the request, or null for no limit. The existing constructor stays and passes null, so the staff module does not change |
| `ApprovalRequest.java`, `StoredRequest.java` | Gain `branchCode` |
| `JooqApprovalRequests.java` | Stores and reads the branch. `lock`, the listing and the expiry of visible requests all take the staff member and share one SQL condition: the branch is null, or the staff member is HQ, or it is their own branch. `lockPending`, used when a request is made, does not filter |
| `ApprovalDecisions.java` | A request hidden by its branch is not found (404), also for its maker. The `APPROVAL_REQUEST_LISTED` record gains the ids returned |
| `ApprovalExpiry.java` | Passes the staff member instead of the username |
| `ApprovalHandler.java`, `package-info.java` | Javadoc: the module applies the branch limit, and a handler only judges the role |

### `customer` module

All in the package `customer`. It uses `approval`, `audit`, `eod`, `security` and `shared`.

| Public type | What it is |
|---|---|
| `Customers` | Interface with `Optional<CustomerSummary> find(String cifNumber)`. Needs a transaction with a tenant. The caller applies its own branch rule and audit, and the Javadoc says so |
| `CustomerSummary` | Record: CIF number, name, home branch, risk level |
| `RiskLevel` | LOW, MEDIUM, HIGH |

| Internal type | What it does |
|---|---|
| `CustomerData`, `Address`, `Employer`, and enums for gender, marital status, source of funds, purpose and PEP status | The data in the spec's table, with bean validation. Text is trimmed and runs of spaces become one. `CustomerData.toString()` is overridden to print no values, and so are the other records that hold personal data |
| `CustomerSubmission` | The body of `POST` and `PUT`: the data plus `differentFrom`, the CIF numbers the maker says are other people |
| `CustomerRules` | Pure: age on the business date, the PEP rule, "other" needing a description, and whether a NIK fits the date of birth and gender |
| `CustomerValues` | Turns customer data into the maps that requests and audit records hold, and back. Dates and amounts are text |
| `CustomerChangeRequests` | Checks a registration or change and calls `Approvals.request` |
| `CustomerRegister` | Applies approved changes, and serves search, view and `Customers` |
| `CustomerApprovalHandler` and four handlers | The four kinds. `mayCheck` is SUPERVISOR or HQ for the normal kinds, and HQ for the high-risk kinds |
| `JooqCustomers` | All SQL on the three tables |
| `CustomerController`, `CustomerErrorHandler`, `CustomerRoleInterceptor`, `CustomerWebConfig` | Endpoints, problem details, and the role check before the body is read, as in `staff` |
| `Customer`, `CustomerMatch`, `CustomerPage`, `CustomerSearch`, and exceptions for not found, invalid, duplicate and changed | Values, responses and refusals |

**Asking for a registration or change** (`CustomerChangeRequests`). It runs in a `TransactionTemplate` and returns an outcome, so that the audit record of a duplicate is kept when the request is refused (R8), as `ApprovalDecisions` does for expiry:

1. Check the tenant and, for a change, find the CIF. One in another branch is not found (R16).
2. Apply `CustomerRules`.
3. Look for the NIK in another CIF, then for possible duplicates not named in `differentFrom`. If there are any, write `CUSTOMER_DUPLICATE_FOUND`, commit, and answer 409 with the CIF number and home branch of each. The list in `differentFrom` must match what is found exactly; a number that was not found is refused the same way.
4. Choose the kind from the risk level, before or after, and call `Approvals.request` with the home branch. The after values also hold `differentFrom` and whether the NIK mismatches the date of birth or gender, for the checker. Neither is stored on the CIF.

For a change, step 3 looks for possible duplicates only when the name, date of birth or mother's maiden name changes.

**Applying** (`CustomerRegister`, inside the approval's transaction): lock the CIF for a change and compare it with "before"; repeat steps 2 and 3, where anything found becomes `ApprovalConflictException`; take the next number for a registration; write the CIF; add a risk level row if the level, its reason or the PEP status changed; audit under the checker. A violation of the unique NIK key also becomes `ApprovalConflictException`.

**Errors.** `CustomerErrorHandler` builds messages from field names only. A body with an unreadable date, number or enum value is answered with the path of the field, not the parser's message, which quotes the value.

### Database

`backend/src/main/resources/db/migration/V<next>__customer.sql` (V11 today):

- `customer`, `customer_risk_level` and `customer_counter` as in the spec, with forced row-level security. The home branch has no foreign key, because `branch` belongs to another module (as `staff_member` does).
- `customer` has a `customer_type` column that allows only `INDIVIDUAL`. Keys: tenant and CIF number; tenant and NIK. Indexes: tenant and lower-case name, for search by first letters; tenant and date of birth, for possible duplicates.
- Check constraints for the formats, the required fields, and "other" with its description.
- `customer_risk_level` has a foreign key to `customer` with the tenant. It also stores the PEP status at that time, so a check constraint can refuse a PEP who is not HIGH.
- Grants: no `DELETE` or `TRUNCATE` on any of them; `UPDATE` on `customer` by column, leaving out the number, type, home branch and creation time; no `UPDATE` on `customer_risk_level`.
- `approval_request` gains `branch_code`, null for existing rows. Its guard function is replaced so that the branch cannot change either.

### Documents

- `docs/adr/0011-one-approval-module-for-maker-checker.md`: requests limited to a branch replace the consequence that says the interface must be extended first.
- `CLAUDE.md`: a module whose records belong to a branch passes that branch to `Approvals.request`.
- `GLOSSARY.md`: Home Branch, Risk Level, PEP.
- `customer/package-info.java`: the public API, and that screening is not built yet.

### Tests

| File | Change |
|---|---|
| `customer/CustomerRulesTests.java` (new) | Unit tests: age at its edges, 29 February, the PEP rule, NIK against date of birth and gender |
| `customer/CustomerTableTests.java` (new) | The database's own rules, as direct SQL under the application role |
| `customer/CustomerApiIntegrationTests.java` (new) | Registering, changing, approving, duplicates, search and view through the API |
| `customer/CustomerAccessTests.java` (new) | Roles, branches and tenants, for every endpoint and for the requests |
| `customer/CustomerTestData.java` (new) | Invented people. Their NIKs use region code 00, which is not issued |
| `approval/ApprovalIntegrationTests.java` | New cases for requests with a branch, with the test-only kind. The listing test also expects the ids |
| `approval/ApprovalRequestTableTests.java` | The branch cannot be changed |
| `TenancyTests.java` | The three tables join the list |

No existing assertion gets weaker.

## Order of work

Write each step's tests first and see them fail. Each step is one commit and ends with its own tests and the module and tenancy tests passing. `./gradlew build` runs once, after the last step.

1. **Requests limited to a branch** (R17, R20). The migration starts here with `approval_request`. Staff requests behave as before, which the existing tests show.
2. **The customer tables** (R5, R11, R13, R23), in the same migration.
3. **Rules and values** (R3, R4, R12), without a database.
4. **Registering** (R1, R2, R5 to R8, R10, R12 to R15, R21), with the two create kinds.
5. **Changing** (R9, R10, R13, R14, R21), with the two update kinds.
6. **Search, view and the public API** (R16, R18 to R20, R22).
7. **ADR 0011, `CLAUDE.md` and `GLOSSARY.md`.**

Then run spec-reviewer, security-reviewer and test-reviewer on the whole change. security-reviewer must PASS.

## Risks

- **Step 1 is the riskiest.** A mistake in the branch condition shows customer data to other branches. One SQL condition serves every path, and `CustomerAccessTests` tries each endpoint from another branch.
- **Customer data in logs.** Database errors already leave out row values (`logServerErrorDetail: false`). Parser and validation messages quote what was typed, so a test captures the log output while sending bad input and looks for the values.
- **The duplicate check can be used to probe** whether someone is a customer elsewhere in the same BPRS. C5 accepts this, and each answer is in the audit log.
- **Possible duplicates are exact matches** on name or mother's maiden name, apart from capitals and spaces. "Moh." and "Mohammad" do not match. The unique NIK remains the firm rule.
- **Registrations in one tenant wait for each other** briefly at approval, because the counter row stays locked until the commit. That is acceptable at branch volumes.
- **HQ of a tenant sees customer data in the audit log**, in before and after values. HQ may see every branch's customers, so this widens nothing.
- **Alternative not taken:** a separate approval list inside `customer`. It would avoid changing `approval`, but ADR 0011 exists to prevent that.

## Proof

| Requirement | Test that proves it |
|---|---|
| R1 | `CustomerApiIntegrationTests`: after a registration, 202 and no CIF; after approval, a CIF in the maker's branch, also when HQ of another branch approves |
| R2 | `CustomerApiIntegrationTests`: numbers follow each other, and a refused approval uses none. `CustomerTableTests`: the number cannot change |
| R3 | `CustomerApiIntegrationTests`: each required field missing, and each format wrong, gives 400 with the field and without the value, in the answer and in the log |
| R4 | `CustomerRulesTests`; `CustomerApiIntegrationTests`: 400 when under 17, or not confirmed as acting for themselves |
| R5 | `CustomerApiIntegrationTests`: a taken NIK gets 409; of two approvals of changes to one NIK at once, one applies. `CustomerTableTests`: the unique key, and the same NIK in two tenants |
| R6 | `CustomerApiIntegrationTests`: a second Pending registration of a NIK gets 409 |
| R7 | `CustomerApiIntegrationTests`: possible duplicates by name and by mother's maiden name; accepted when named; refused again when the list changed; the checker sees the list |
| R8 | `CustomerAccessTests`: a match in another branch shows number and branch only, and its audit record is kept |
| R9 | `CustomerApiIntegrationTests`: a change applies only on approval, with before and after; a second Pending change gets 409; number and home branch stay |
| R10 | `CustomerApiIntegrationTests`: the CIF changed since, the NIK taken since, and a new possible duplicate each give 409 and stay Pending |
| R11 | `CustomerTableTests`: delete is refused. `CustomerApiIntegrationTests`: the audit record holds the earlier values |
| R12 | `CustomerRulesTests` and `CustomerTableTests`: a PEP, or family or associate, who is not HIGH is refused |
| R13 | `CustomerApiIntegrationTests`: two levels are kept, with maker and checker. `CustomerTableTests`: no update or delete |
| R14 | `CustomerAccessTests`: a supervisor gets 403 on a HIGH registration, a change to HIGH and a change from HIGH; HQ may approve |
| R15 | `CustomerAccessTests`: every role against registering, changing and approving |
| R16 | `CustomerAccessTests`: every role against search and view; 404 for another branch; the platform operator gets 403 |
| R17 | `ApprovalIntegrationTests` and `CustomerAccessTests`: another branch neither lists nor decides a request (404), nor does its maker after moving; HQ does; staff requests are unchanged |
| R18 | `CustomerApiIntegrationTests`: each criterion, `%` and `_` taken literally, paging, a masked NIK, and 400 with no criterion |
| R19 | `CustomerApiIntegrationTests`: the whole record comes back as registered |
| R20 | `CustomerApiIntegrationTests`: the search record has the masked NIK and the numbers returned; the view record names the CIF. `ApprovalIntegrationTests`: the listing record has the ids |
| R21 | `CustomerApiIntegrationTests`: the records name the checker and carry the request id |
| R22 | `CustomerApiIntegrationTests`: `Customers.find` for a known and an unknown number. `ModularityTests` |
| R23 | `CustomerAccessTests`: tenant B finds, changes and approves nothing of A's, and has its own numbers; no tenant throws `IllegalStateException`. `TenancyTests` for the tables |
| R24 | The tests above |

No golden, jqwik or EOD scenario test is needed: no money moves, and nothing is calculated beyond an age.

## Changes made while building

- The migration and the branch limit on requests are one commit, and so are steps 3 to 6, because the rules, the register and its tests depend on each other.
- Applying any change first locks the tenant's counter row, for changes as well as registrations. Two approvals at once therefore cannot both miss each other as possible duplicates.
- Naming CIF numbers in `differentFrom` when there are no possible duplicates gets 400, because there is no list to answer with. Any other mismatch gets 409 with the current list, as planned.
- Looking up a CIF that is not there, or belongs to another branch, is audited as `CUSTOMER_VIEW_NOT_FOUND`, as journal inquiry does.
- A body holds the data under `customer`, beside `differentFrom`, and a view returns it under `customer` too.
- `CustomerContext`, `CustomerConfig`, `CustomerKind` and `Text` are added. One handler class serves the four kinds. `CustomerWebConfig` holds only the interceptor, because tests of the web layer load it without the services. The exceptions are for not found, invalid and existing customers.
- The tests share `CustomerApiTest`, and `ApprovalIntegrationTests` builds the `ApprovalRequest` it expects with the new field.
- `Strict` reads enums, dates and `actsForSelf` from JSON, because Jackson reads the number 0 as an enum's first constant and 1 as `true`.
- A maker who also holds HQ changes only their own branch's customers, as R15 says. Asking to change a CIF that is not there, or belongs to another branch, is audited as `CUSTOMER_CHANGE_NOT_FOUND`.
- A second Pending request for a subject no longer runs into the unique key, which would have written the NIK to PostgreSQL's log. Approval and audit records do not print the values they carry.
