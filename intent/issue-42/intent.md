# Intent: Customer records (CIF) for entities (badan usaha)

Source: issue #42, captured 2027-01-02.

## Problem

Only individuals can be registered as customers (#35). A company, koperasi or yayasan cannot have a CIF, so it cannot hold a tabungan or deposito, or take murabahah. When the customer spec was accepted, entities (badan usaha) were agreed as the next step. The reference is the AB NG manual, Modul CIF V1.2, which registers an entity with its licences, its management and its beneficial owners.

## Proposed outcome

Branch staff can register an entity as a customer, find it again and change it, with a second staff member approving each registration and change, as for individuals.

1. Registering an entity makes an Approval Request. The CIF exists only once a checker approves it, and its number comes from the same sequence as individuals.
2. The CIF holds the identification data that POJK 8/2023 requires for a korporasi. A registration with any of it missing or malformed is refused.
3. It records the entity's management, who may act for it and on what basis, and its beneficial owners. An entity without a beneficial owner is refused.
4. An entity has at most one CIF in a tenant, also when two staff register it at the same time. The maker is told about existing customers that may be the same entity.
5. Each entity has a risk level, with earlier levels kept. It takes account of its beneficial owners and of politically exposed persons.
6. Staff can search for entities and open one record, in the same search as individuals and with the same limits by role and branch.
7. Changing an entity, including its people, goes through an Approval Request with before and after values.
8. Every registration, change, search and view is in the audit log.
9. Other modules can tell from the customer module's public API whether a CIF is an individual or an entity.
10. What works for individuals stays as it is.
11. Tests for each criterion, including cross-tenant and cross-branch.

## Affected users and systems

- Roles: TELLER, BACKOFFICE, SUPERVISOR and HQ. The platform operator, ACCOUNTING and DPS get no access to customer data.
- Modules: `customer`, and the `frontend` if screens are included.

## Constraints

- POJK 8/2023 on APU PPT and PPPSPM, Perpres 13/2018 on beneficial owners, and UU 27/2022 on personal data.
- ADR 0004, 0007, 0008 and 0011.
- The decisions in `intent/issue-35/spec.md` stand where they apply: who registers and approves, HQ approval at high risk, what is shown about a customer of another branch, and no extra encryption.
- Customer data never appears in URLs, application logs or error messages.
- Depends on #35 (done) and #39 (screens, in progress). The code starts after #39 is merged.
- Out of scope, each needing its own issue: DTTOT and DPPSPM screening, document and signature images, individuals who act for someone else, minors and foreigners as customers, and importing customers from an old core.
- security-reviewer must PASS.

## Open questions

- Which kinds of entity come first?
- How are beneficial owners decided, and who does it?
- Must every entity have an NPWP?
- Whose status as a politically exposed person makes the entity high risk?
- Should this issue include the screens?
