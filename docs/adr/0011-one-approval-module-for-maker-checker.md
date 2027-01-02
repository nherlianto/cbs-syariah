# One approval module for every maker-checker action

Maker-checker applies to many actions across modules: Staff Member changes, account opening, financing disbursement, reversals, parameter changes, and over-limit cash. Rather than each module building its own pending state, a single `approval` module owns the Approval Request (maker, kind, before and after values, status) and the rules that are the same everywhere: the maker cannot check their own request, nor can the staff member the request is about; a rejection needs a reason; the maker may withdraw a Pending request; and a request expires after a set number of business days. An Approval Request belongs to one tenant (ADR 0008), and only staff of that tenant may check it. Each owning module registers a handler for its kinds of request; the approval module calls it to apply the change once a checker approves, and the owning module decides who may check its kinds. Staff Member changes are the first to use it.

## Considered Options

- **Pending state inside each module.** Simpler for the first case, but the shared rules would be re-implemented, and drift, in five or more modules.

## Consequences

- **One Pending request per subject.** A second request for the same record is refused, for every kind, until the first is decided or expires.
- **Applying is atomic.** The Approved status, the change and both audit records commit together. A handler checks again that the record still matches "before"; if not, the request stays Pending, and the checker rejects it or the maker withdraws it.
- **Another system may fail.** A handler calls it last. Everything then rolls back, the request stays Pending with a fixed error code, and approving again is safe.
- **The change is audited under the checker**, whose action applied it, with the Approval Request id. The request names the maker.
- **The maker may be the staff member the request is about** (issue #5, C1). A tenant starts with two HQ Staff Members, and if one could only be changed at the other's request, nobody would be left to check it. Someone else still has to approve. A module may refuse such requests for its own kinds, as role changes will (issue #4).
- **Expiry counts Monday to Friday** and ignores public holidays, because there is no holiday calendar (C3). The default is 5 business days, and a tenant may have its own setting. The last day is fixed when the request is made.
- **Nobody decides an expiry.** EOD expires overdue requests when it opens the next date, recorded under the System Actor (issue #21). It leaves out a request that someone is deciding at that moment; that one expires when it is listed, acted on, or stands in the way of a new one. The audit record then names the staff member whose action brought it to light, marked as automatic (C2).
- **Who may check depends on the kind, not on the request.** Listings filter by kind in the database. A rule that depends on the values needs a second kind: customers who are, were or become high risk have kinds that only HQ checks (issue #35, C4).
- **A request may be limited to one branch** (issue #35). The owning module names the branch when the record belongs to one. Staff of other branches, except HQ, neither see the request nor can act on it: they get 404, and so does its maker after moving to another branch. The approval module applies this itself, so a handler cannot forget it. Requests without a branch, such as staff changes, are not limited.
- **The DPS checks products itself** (issue #53, C2). HQ enters the product with the number and date of the signed opinion, and only a staff member with the DPS role may approve it. Approving records the DPS approval and activates the version together. A tenant therefore needs at least one DPS member with a login.
- **A listing is audited with the ids it showed**, because requests can hold customer data.
- **A request about a staff member is hidden from them only in the approvals list.** An HQ Staff Member can still find it in the audit log, which HQ reads in full, but cannot decide it. Revisit this for role changes (issue #4) if the subject must not know.
