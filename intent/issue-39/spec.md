# Spec: First back-office screens: customer registration, search and approval inbox

From: intent.md (issue #39).

The requirements follow the decisions recorded under Areas of concern. "The form" is the customer form. "The inbox" is the list of Approval Requests.

## Requirements

**Getting around**

- **R1.** A menu offers only what the caller's roles allow (table under Design). Someone with several roles gets all of their screens. Opening the address of a screen that is not allowed shows "no access" and sends no request. (Criterion 7)
- **R2.** Staff who may search customers start at the search screen, others at the inbox. The header keeps the name, branch, roles and log out. (Criterion 7)
- **R3.** All text on screen is in Bahasa Indonesia, including the login screen, dates and amounts. Glossary terms keep their Indonesian form (C1).

**Registering**

- **R4.** TELLER and BACKOFFICE can fill in the form, with every field in the spec of #35. It marks what is required, and shows a description field only when source of funds or purpose is "other". Nationality is fixed to Indonesia. (Criterion 1)
- **R5.** Before sending, the form checks what needs no server: required fields, formats, lengths, and that a PEP is HIGH. Choosing a PEP status sets the risk level to HIGH and locks it. Age is checked by the server only, because it depends on the business date. (Criterion 2)
- **R6.** A 400 marks each field the server names, with a message that states the rule for that field. An error for no known field appears above the form. Nothing typed is lost. (Criterion 2)
- **R7.** When accepted, the screen says that the customer does not exist yet, gives the request number, and says who can approve: the branch SUPERVISOR or HQ, or only HQ when the risk level is HIGH. It links to the maker's own requests. (Criterion 1)
- **R8.** While a registration is being sent it cannot be sent again. Leaving a form with unsent data asks first. (Criterion 2)
- **R9.** The form has no default for the risk level, the PEP status or "acting for themselves". The maker must choose each. (Criterion 1)

**Existing customers**

- **R10.** When the NIK is taken, the screen shows the CIF number and home branch code of that customer and offers no way to continue. (Criterion 3)
- **R11.** For possible duplicates, it lists the CIF number and home branch code of each. The maker can send again only after ticking every one as a different person. If the server then returns a different list, the ticks are cleared and the new list is shown. Changing the name, date of birth or mother's maiden name also clears them. (Criterion 3)
- **R12.** When the person already has a Pending request, the screen says so. (Criterion 3)

**Searching and viewing**

- **R13.** TELLER, BACKOFFICE, SUPERVISOR and HQ can search by CIF number, NIK or the first letters of a name (at least 3), optionally with a date of birth. Nothing is searched until they press Search, because each search is audited. (Criterion 4)
- **R14.** Results show the CIF number, name, date of birth, masked NIK, home branch and risk level, in pages. No results is said plainly, with a reminder, except to HQ, that only the staff member's own branch is searched. (Criterion 4)
- **R15.** Opening a result shows the whole record. A CIF that does not exist and one of another branch give the same message. Going back shows the earlier results without searching again. (Criterion 4)

**Changing a customer (C2)**

- **R16.** TELLER and BACKOFFICE can open the form filled with the record of a customer of their own branch. R5 to R12 apply, and before sending, the screen lists what will change. With no change, it cannot be sent. HQ approves when the risk level is HIGH before or after. (C2)
- **R17.** A maker can open a registration of their own that was rejected, withdrawn or expired in the form, filled in, to correct and send as a new request. The reason for a rejection stays visible. (C2)

**The inbox**

- **R18.** Every staff member has two lists: requests waiting for them to check, and requests they made. Each row shows the kind, whose record it is, the maker, when it was made, the last day to decide and the status. It never shows a NIK. (Criterion 5)
- **R19.** The list to check holds only Pending requests that the staff member may decide. The list they made can be filtered by status. Both are paged by the server, so a request never goes missing because of others on the same page. (Criterion 5)
- **R20.** Opening a request shows every value asked for. For a change, it shows before and after side by side with the differences marked. A warning stands at the top when the NIK does not fit the date of birth or gender, when the maker named possible duplicates as different people (with their CIF numbers), and when the risk level is HIGH. (Criterion 6)
- **R21.** Approve and Reject appear only inside an opened request, never in the list, and only to someone who may decide it. Approving asks for confirmation. Rejecting needs a reason of 1 to 500 characters. (Criterion 6)
- **R22.** The maker of a Pending request can withdraw it after confirming, and cannot approve or reject it. (Criterion 6)
- **R23.** When a decision is refused because the request is already decided or has expired, or the record or the data has changed since, the screen says which, and shows the request's state again. When another system failed, it says that nothing changed and that approving again is safe. (Criterion 6)
- **R24.** Staff Member requests work in the same inbox. A kind that the screens do not know yet can be read, with its raw field names, but not decided. (Criteria 5, 6)
- **R25.** The inbox loads when opened and when Refresh is pressed. It does not poll and has no unread count, because every listing is audited and shows customer data. (Criterion 8)

**Protecting customer data**

- **R26.** A browser address may hold a CIF number, as the API's do, and no other customer data. Nothing about a customer goes to browser storage or the console. Unsent forms and results are kept in memory only, and are gone after a reload or log out. (Criterion 8)
- **R27.** After 15 minutes without a key press, click or scroll, the staff member is logged out and the screen cleared, with a warning one minute before (C3).
- **R28.** When the session has ended, the screens say so and offer to log in again. Any other failure shows a plain message and a way to try again, never a server's raw text. (Criterion 2)

**Upkeep and tests**

- **R29.** Opening each screen, old and new, logs no deprecation warning from Ant Design. (Criterion 9)
- **R30.** Each requirement has a test that fails without it. The complete path (register, approve, find, view) is also run in a real browser against the running application, with invented customers, before the PR is opened. (Criterion 10)

## Design

### Screens

| Screen | Address | Roles |
|---|---|---|
| Customer search | `/customers` | TELLER, BACKOFFICE, SUPERVISOR, HQ |
| Registration | `/customers/new` | TELLER, BACKOFFICE |
| Customer record | `/customers/{cifNumber}` | as search |
| Change | `/customers/{cifNumber}/edit` | TELLER, BACKOFFICE, own branch |
| Inbox | `/approvals` | every staff role |

ACCOUNTING and DPS see only the inbox. It is empty for them today, and later kinds (#20) will need it. Hiding a screen is a convenience: the backend already refuses each of these calls.

The form is one page with the groups of the #35 spec: identity, address, contact, work and money, relationship, risk. A group is never hidden while it has an error.

### Frontend structure

- One folder per backend module (`customer`, `approval`), beside `auth`. One shared API client adds the token and turns problem details into typed errors.
- Amounts stay text from input to request, and are formatted without becoming a JavaScript number, which would lose digits. Birth dates are sent as the date typed, with no time zone. Times are shown in the computer's time zone, with its name.
- New dependencies: a router, and for tests Vitest with Testing Library. The plan names the versions.
- After logging in again, staff land on their start screen, not where they were.

### Backend changes

Small, and in two modules. There is no migration.

| Change | Why |
|---|---|
| `GET /api/approvals` takes an optional `list`: `TO_CHECK` (kinds the caller may check, made by someone else) or `MADE_BY_ME`. Without it, it answers as today. The audit record of the listing holds the choice | R19. Today both come mixed in one page, so sorting them in the browser would leave gaps |
| Refusals of `/api/customers` and `/api/approvals` carry a fixed `code` beside the English text, such as `NOT_PENDING` or `NIK_TAKEN` | R12, R23. The screens choose their text by code, so that rewording an English message cannot break them |

Codes never contain customer data. Existing fields, such as `reason` and `existing`, do not change.

### Documents to change in the build

- **`CLAUDE.md`**: `npm test` joins the frontend checks, and the language rule of C1.
- No ADR: no architectural decision is made.

## How each constraint is met

| Constraint | Met by |
|---|---|
| Every row has a tenant, every transaction is tenant-scoped | No table changes. No screen sends a tenant; it comes from the token |
| Isolation is tested | `list` keeps the existing branch and tenant conditions, with tests for other branches and tenants |
| Staff see only their own branch | Enforced by the backend as decided in #35. R10, R11 show only what #35 C5 allows |
| Platform operator never sees customer data | Gets the message the back office shows today, and no menu |
| Maker-checker | R7, R18 to R22. The backend refuses a maker who checks their own request, whatever the screen shows |
| Every action is audited | Already done by the APIs. R13, R15, R25 avoid records of things nobody asked to see |
| Customer data stays in Indonesia | R26. No outside script, font, analytics or error-reporting service is added |
| Business date | R5: the browser's clock is never used for a rule |
| Money | Amounts are text in the browser, and `Money` in the backend as today |
| Glossary | R3 |
| Ledger invariants, sharia rules, golden tests | Not touched: no money moves and nothing is calculated |

## Out of scope

- Screens for the staff directory, the audit log, the ledger and the platform operator. Staff Member *requests* can be decided here, but not made.
- Notifying a checker, and searching or sorting the inbox.
- What #35 still lacks before real customers: DTTOT and DPPSPM screening, copies of the KTP and signature, and retention.
- Printing, phone-sized layouts, and choosing a language.

## Areas of concern

C1. **Language of the screens.** The few words on screen today are English. No document says which language staff get, and `GLOSSARY.md` mixes both. Code, API and comments stay English either way.
- Option A (recommended): Bahasa Indonesia only. The users are BPRS branch staff, and the form copies the KTP, which is in Indonesian.
- Option B: English only. It is slightly less work now, but every screen has to be translated before a BPRS uses it.
- Option C: both, with a switch. Each text is written and checked twice, on every screen from now on.

Owner: product
Decision: Option A (2027-01-02).

C2. **Changing a customer, and correcting a rejected registration.** The first screens were agreed as registration, search and the inbox (#35, C2). The API can already change a customer, and the inbox has to show such requests anyway.
- Option A (recommended): include both (R16, R17). They reuse the same form. Without them, a typo found by the checker means typing more than 20 fields again, and a wrong address cannot be corrected in the browser.
- Option B: only the three agreed screens. The review is smaller, and these follow in their own issue.

Owner: product
Decision: Option A (2027-01-02).

C3. **A computer left unattended.** These are the first screens with customer data on them. Keycloak ends a session after 15 idle minutes, but the back office renews its login in the background, so an open tab can stay logged in for up to 10 hours with nobody there.
- Option A (recommended): log out after 15 minutes without activity (R27), the idle time already set in Keycloak. A form being filled in is lost, after a one-minute warning.
- Option B: the same after 5 minutes. It is safer at an open counter, but interrupts staff who are talking with a customer.
- Option C: leave it as it is, and rely on staff locking their computer.

Owner: security
Decision: Option A (2027-01-02).
