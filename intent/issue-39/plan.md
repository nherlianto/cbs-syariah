# Plan: First back-office screens: customer registration, search and approval inbox

From: intent.md and spec.md (issue #39). C1 to C3 are all decided as option A.

Backend paths are under `backend/src/main/java/id/cbs/syariah/`, screens under `frontend/src/`. There is no migration.

## Files that change

### Backend

| File | Change |
|---|---|
| `approval/ApprovalList.java` (new) | Enum: `TO_CHECK`, `MADE_BY_ME` |
| `approval/ApprovalController.java`, `ApprovalDecisions.java` | Optional `list` parameter, passed on and added to the listing's audit record when given. An unknown value gets 400, as an unknown status does |
| `approval/JooqApprovalRequests.java` | `findPageVisibleTo` narrows its existing condition: `TO_CHECK` is a checkable kind, not made by the caller and not about them; `MADE_BY_ME` is the caller as maker. Both stay inside `inBranchOpenTo` |
| `approval/ApprovalConflictException.java` | Gains a fixed `code`, given by the module that throws it |
| `approval/ApprovalErrorHandler.java` | Adds `code` to each refusal, and `requestStatus` to `NOT_PENDING` (`status` is the HTTP status in every problem detail) |
| `customer/CustomerRegister.java`, `staff/StaffApprovalHandler.java` | Pass the code |
| `customer/CustomerErrorHandler.java` | Adds `code` to each refusal |

| Codes | From |
|---|---|
| `INVALID`, `NOT_FOUND`, `PENDING_REQUEST_EXISTS`, `NIK_TAKEN`, `POSSIBLE_DUPLICATE` | `/api/customers` |
| `INVALID`, `NOT_FOUND`, `NOT_ALLOWED`, `NOT_PENDING`, `OTHER_SYSTEM_FAILED` | `/api/approvals` |
| `RECORD_CHANGED`, `NO_LONGER_VALID`, `NIK_TAKEN`, `POSSIBLE_DUPLICATE`, `USERNAME_TAKEN`, `EMAIL_TAKEN` | approving, given by the owning module |

A 401, and the 403 for a role, have no body today and stay so. The screens go by the status.

### Frontend: shared

| File | What it does |
|---|---|
| `package.json` | Adds `react-router` 8, and for development `vitest` 5, `jsdom`, and Testing Library (`react`, `dom`, `user-event`, `jest-dom`). Adds the script `test` |
| `vite.config.ts`, `src/test/setup.ts` | Test environment. The setup fails any test in which something is logged to the console or written to browser storage |
| `index.html`, `main.tsx` | Language `id`, Ant Design's Indonesian texts and Indonesian dates |
| `App.tsx` | Becomes the frame: header, menu by role, and the routes |
| `auth/RequireLogin.tsx` | Indonesian. Shows its error page only when nobody is logged in: today one failed background renewal replaces the whole application, and would lose a form. Uses `description` instead of `tip`. Tells a session that ended apart from a first visit |
| `auth/useStaff.ts` | Loads the staff member once and shares it, and says which roles allow what |
| `auth/IdleLogout.tsx` (new) | R27 |
| `api/client.ts` (new) | The only caller of `fetch`. Adds the token, and turns an answer into data or an `ApiError` with status, code and field errors |
| `format.ts`, `components/AmountInput.tsx` (new) | Dates, times and amounts. Amounts stay text |

### Frontend: modules

| File | What it does |
|---|---|
| `customer/types.ts`, `labels.ts`, `rules.ts` | The API's shapes, the Indonesian text of each field and choice, and one rule text per field, used both by the form's own check and for a field the server refuses |
| `customer/CustomerForm.tsx` | The form, for registering, changing and correcting |
| `customer/DuplicatePanel.tsx` | R10, R11 |
| `customer/RegisterPage.tsx`, `ChangePage.tsx`, `SearchPage.tsx`, `CustomerPage.tsx` | The screens |
| `customer/SearchState.tsx` | Keeps criteria and results in memory, above the routes, for going back (R15) |
| `approval/ApprovalsPage.tsx`, `ApprovalDetail.tsx`, `kinds.ts` | The two lists, the opened request, and what each known kind is called and which fields it has |
| `approval/CorrectionState.tsx` | Hands the values of a refused registration to the form, in memory (R17) |

Each new file with behaviour has a test file beside it.

### Other files

- `infra/keycloak/cbs-realm.json`: Keycloak's own login page in Indonesian. Keycloak 26.4 has no Indonesian translation, so the realm carries the texts of the login and password pages. It applies on a fresh import only.
- `CLAUDE.md`: `npm test` joins the frontend commands and checks, and screens are in Bahasa Indonesia while code, API and comments are in English.

## How the harder parts work

- **Routing starts after login.** The router is created once the staff member is loaded, so that it never sees the `?code=` that Keycloak adds to the address. Menu and routes use one table of screens and roles, so they cannot disagree. A screen that is not allowed is never mounted, so it sends nothing.
- **Nothing goes in the router's `state`.** The browser keeps that in its history. Search results and corrections pass through React memory instead.
- **Leaving a form** asks through the router, and for a reload or closed tab through the browser's own question. Logging out for inactivity turns that question off first.
- **Possible duplicates.** The form sends `differentFrom` only when every listed CIF is ticked. Any new answer, or a change of name, date of birth or mother's maiden name, replaces or clears the list. If the server says there is nobody left to name, the form sends once more without the list.
- **Inactivity.** The time of the last key press, click or scroll is compared with the clock every few seconds and when the tab is shown again, so that a sleeping computer or a slowed background tab still logs out. Tabs tell each other about activity through a `BroadcastChannel`, which stores nothing. Otherwise an idle tab would end the session of the one in use. If Keycloak cannot be reached, the login is dropped and the screen cleared anyway.
- **After a refused decision**, `NOT_PENDING` brings the actual status, which the opened request then shows without its buttons. For other refusals it stays Pending, with the reason shown.
- **Whose record** a row is about is the full name in the request, plus the CIF number for a change. The subject of a registration is a NIK, so the row never uses it.

## Order of work

Write each step's tests first and see them fail. Each step is one commit that builds and passes its own tests.

1. **Backend: `list` and codes** (R12, R19, R23).
2. **Frame**: test setup, API client, language, menu, routes, login, deprecated settings (R1 to R3, R28, R29).
3. **Logging out when idle** (R27), before any customer data is on a screen.
4. **Search and record** (R13 to R15).
5. **Registration** (R4 to R12).
6. **Inbox** (R18 to R25).
7. **Change and correction** (R16, R17). Last, because they use the form and the inbox.
8. **Keycloak's texts and `CLAUDE.md`** (R3).

Then `./gradlew build`, `npm test`, `npm run lint` and `npm run build`, and the complete path in Chromium against the running application, for both tenants' staff and with invented customers. Screenshots go in the PR. Last, spec-reviewer, security-reviewer and test-reviewer on the whole change. security-reviewer must PASS.

## Risks

- **Step 1 is the riskiest.** It touches the query that decides who sees a request. The new condition is only ever added to the existing one, and the existing tests stay as they are.
- **A checker approves without reading.** The screen cannot prevent that, but approving is only possible inside the opened request, with warnings on top and a confirmation.
- **The form's rules can drift from the server's.** The server decides. A rule missing from the form shows up as an error on the field after sending.
- **A form is lost** when the session ends or after 15 idle minutes (C3). Keeping a draft would mean storing customer data in the browser.
- **The search for duplicates runs at each send**, and is audited each time. That is how #35 works already.
- **React's development mode runs effects twice**, so opening a record writes two audit records on a developer's machine. The production build does not.
- **Node.js 22.22 or later is needed** by the router and the test environment.
- **Alternatives not taken.** Sorting the two lists in the browser: pages would have gaps. A browser test suite kept in the repository: there is no CI to run it yet, so the browser run is done by hand for now.

### Checked before writing this plan

- The libraries install beside React 19, Vite 8 and TypeScript 7, and a test of an Ant Design form with the router's leave question passes.
- Ant Design reports the two deprecated settings through the console, so the test setup catches them.
- Keycloak 26.4 shows Indonesian texts that come from the realm file.

## Proof

Frontend tests are named by their file, `*.test.ts(x)`. They run the real screens against a fake `fetch`.

| Requirement | Test that proves it |
|---|---|
| R1 | `App`: menu for each role and for several roles; an address that is not allowed shows "no access" and sends nothing |
| R2 | `App`: start screen for each role, and the header |
| R3 | `App`, `RequireLogin`: Indonesian texts. `client`: a server's English text never reaches the screen. Keycloak's page: browser run |
| R4 | `CustomerForm`: every field, which are required, description only with "other", and the exact body that is sent |
| R5 | `rules`: each format and length at its edges. `CustomerForm`: PEP sets and locks HIGH; no age check |
| R6 | `RegisterPage`: a 400 marks its fields, an unknown field appears on top, and the values stay |
| R7 | `RegisterPage`: request number and who approves, for HIGH and for the others |
| R8 | `RegisterPage`: two quick clicks send once; leaving asks, and does not ask after sending |
| R9 | `CustomerForm`: the three choices start empty and are required |
| R10 | `RegisterPage`: a taken NIK shows number and branch and no way on |
| R11 | `RegisterPage`: sending needs every tick; a new list and a changed name clear them |
| R12 | `RegisterPage`: its own text. `CustomerApiIntegrationTests`: the code |
| R13 | `SearchPage`: nothing is sent before Search; criteria go in the body |
| R14 | `SearchPage`: columns, pages, and the empty result for branch staff and for HQ |
| R15 | `CustomerPage`: the whole record; one message for 404; going back sends no new search |
| R16 | `ChangePage`: differences listed, no change cannot be sent, not offered for another branch or to SUPERVISOR and HQ; who approves |
| R17 | `ApprovalDetail`, `RegisterPage`: offered to the maker of a rejected, withdrawn or expired registration only; form filled in; reason visible |
| R18 | `ApprovalsPage`: both lists and their columns, and no NIK |
| R19 | `ApprovalIntegrationTests`: each `list` value with paging and status, a maker who may also check, a request about the caller, another branch, another tenant, and the audit record; without `list` nothing changes. `ApprovalsPage`: what it asks for |
| R20 | `ApprovalDetail`: every value of every kind, differences marked, each warning alone and absent when not due |
| R21 | `ApprovalDetail`: no buttons in the list; confirmation; reason of 0, 1, 500 and 501 characters |
| R22 | `ApprovalDetail`: the maker can only withdraw, and only while Pending |
| R23 | `ApprovalDetail`: a text for each code, and the status shown after. `ApprovalIntegrationTests`, `CustomerApiIntegrationTests`, `StaffApprovalIntegrationTests`: the codes |
| R24 | `ApprovalDetail`: staff requests, and an unknown kind without buttons |
| R25 | `ApprovalsPage`: one request on opening and one per Refresh, none as time passes |
| R26 | Test setup: storage and console in every test. `App`: the addresses, and the browser's history state, after a complete path |
| R27 | `IdleLogout`: warning at 14 minutes, logout at 15, after sleep, activity here and in another tab, and with Keycloak unreachable |
| R28 | `client`, `RequireLogin`: 401, 403, 5xx, no connection; a failed renewal keeps the screen |
| R29 | Test setup, in every test, as each screen has one. Browser run: the console |
| R30 | The tests above, and the browser run reported in the PR |

Tenant isolation is proved in the backend tests of R19. No golden, jqwik or EOD scenario test is needed: no money moves, and nothing is calculated.

## Changes made while building

- `NOT_PENDING` carries the request's status as `requestStatus`, because `status` is the HTTP status in every problem detail.
- `dayjs` is not added. Dates are typed as dd/mm/yyyy and formatted without a library.
- The router and the frame are in `Screens.tsx`, and `App.tsx` only puts login, the idle logout and the staff member around them. `auth/session.ts` ends a session for one of three reasons. Logging out is a route, so that an unsent form asks first.
- Sending the form, with its refusals and duplicates, is in `customer/CustomerEditor.tsx`, which registering and changing share. `LeaveGuard.tsx`, `ValueSections.tsx` and `values.ts` are shared by several screens.
- After a logout for inactivity, Keycloak sends the browser back with `?keluar=tidak-aktif`, so that the login screen can say why.
- Going back to the list after a decision loads it again, which writes one audit record. Taking the request out on screen only would shift the pages and hide a request (R19).
- When a session ends in one tab, the other tabs of the browser clear their screens too. A 401 ends only the tab that got it, because another tab may hold an unsent form and a login that still works. Before logging out, `auth/keycloak.ts` asks whether Keycloak answers. If it does not, the login is dropped here and the screen says that the session there may still be open.
- Keycloak takes its texts for e-mails from the same place as its pages, so the e-mail that asks a new Staff Member to set a password is in Indonesian too. `KeycloakWriteThroughTests` now expects that text.
- A 400 that Spring itself gives, such as for an unknown `list`, carries `code` `INVALID` too.
- There is no `AmountInput` file: it is part of `CustomerForm.tsx`. Some test files cover several source files: the form is in the `RegisterPage` tests, the record in `SearchPage`, one request in `ApprovalsPage`, and `api/client.ts` in `messages` and the screens' own tests.
- Steps 2 to 7 are one commit, because the menu, the screens and their tests depend on each other.
- Choosing a menu item again starts its screen again: an open request goes back to the list, and the registration form empties, after asking when something in it is unsent. The browser run showed that the menu did nothing there.
