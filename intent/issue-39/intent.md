# Intent: First back-office screens: customer registration, search and approval inbox

Source: issue #39, captured 2027-01-02.

## Problem

Branch staff cannot use what has been built for customers. Registering, searching and approving work only through the API (#35, #5). In the browser there is a login and an almost empty home page. Staff changes, which HQ must approve, have the same gap.

## Proposed outcome

Staff can register a customer, find one again, and decide Approval Requests, all in the back office.

1. A TELLER or BACKOFFICE staff member can fill in and send a customer registration, and is told that it waits for approval and who can approve it.
2. Anything wrong with the registration is shown at the field concerned, and what was typed is kept.
3. When the person is, or may be, a customer already, the maker sees the CIF number and home branch of each, and can say that possible duplicates are different people. A NIK that is taken cannot be overridden.
4. Staff can search by CIF number, NIK or name, with or without a date of birth, page through the results, and open a customer's record.
5. Staff can see the Approval Requests waiting for them, apart from those they made themselves.
6. A checker sees everything a request asks for, including what changes and any warning, before approving it or rejecting it with a reason. A maker can withdraw their own Pending request.
7. Staff are offered only the screens and actions their roles allow. The backend's checks stay the ones that count.
8. Customer data does not appear in browser addresses, browser storage or the browser console.
9. The existing login and home screens no longer use deprecated Ant Design settings.
10. Tests for each criterion.

## Affected users and systems

- Roles: TELLER, BACKOFFICE, SUPERVISOR and HQ. ACCOUNTING and DPS get no customer screens.
- The `frontend`, and the `approval` and `customer` APIs where the screens need something they do not give yet.

## Constraints

- Depends on #5 (approval) and #35 (customer records), both done.
- The decisions in `intent/issue-35/spec.md` stand: who registers and approves, and what is shown about a customer of another branch.
- ADR 0007 (customer data stays in Indonesia) and ADR 0011 (approval).
- Out of scope: screens for the staff directory, the ledger and the audit log; DTTOT and DPPSPM screening; copies of the KTP and signature.
- security-reviewer must PASS.

## Open questions

- Which language should the screens use? The few words on screen today are English, and the staff are Indonesian.
- Should staff also be able to change a customer from these screens? The API can already do it.
- What should happen when a computer is left unattended with a customer's data on the screen?
