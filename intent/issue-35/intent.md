# Intent: Customer records (CIF) for individuals

Source: issue #35, captured 2027-01-01.

## Problem

Nothing in the system knows who a customer is. Tabungan, deposito and murabahah all need a CIF to belong to, so none of them can start. Today each BPRS keeps customer records in its old core (the reference is the AB NG manual, Modul CIF V1.2), where every new or changed record is authorised by a second staff member.

## Proposed outcome

Branch staff can register an individual customer, find the record again, and change it, with a second staff member approving each addition and change.

1. Registering a customer makes an Approval Request. The CIF exists, with its own number, only once a checker approves it.
2. A CIF holds the identification data that POJK 8/2023, Pasal 25, requires for an individual. A registration with any of it missing or malformed is refused.
3. A NIK belongs to at most one CIF in a tenant, also when two staff register it at the same time. Two tenants can each have a CIF with the same NIK.
4. Before a registration is accepted, the maker is told about existing customers who may be the same person, and the checker sees what the maker was told.
5. Changing a customer's data goes through an Approval Request with before and after values, and history is kept.
6. Each CIF has a risk level (low, medium or high). Earlier levels are kept. A politically exposed person is always high.
7. Staff can search customers by CIF number, NIK or name, and open one record. They see only their own branch's customers, unless they are HQ. The same limit applies to customers' Approval Requests.
8. Every registration, change, search and view is in the audit log.
9. Other modules can look up a CIF through the customer module's public API.
10. Tests for each criterion, including cross-tenant and cross-branch.

## Affected users and systems

- Roles: TELLER, BACKOFFICE, SUPERVISOR and HQ. The platform operator, ACCOUNTING and DPS get no access to customer data.
- Modules: `customer` (new), and `approval`, which cannot yet limit a request to one branch.

## Constraints

- POJK 8/2023 on APU PPT and PPPSPM, and UU 27/2022 on personal data.
- ADR 0004, 0007, 0008 and 0011.
- Customer data never appears in URLs, application logs or error messages.
- Depends on #5 (approval) and #6 (audit log), both done.
- Out of scope, each needing its own issue: DTTOT and DPPSPM screening, Dukcapil checks, document and signature images, walk-in customers, internal blacklist, and importing customers from an old core.
- security-reviewer must PASS.

## Open questions

- Should this issue also cover entities (badan usaha), minors, foreigners, and customers acting for someone else?
- Should it include back-office screens? There are none yet for any banking function.
- Which roles may register customers, and which may approve?
- How is the risk level decided, and who approves a high-risk customer?
- What may a branch be told when a person is already a customer of another branch?
- Does customer data need encryption in the database beyond that of the disk?
