# One approval module for every maker-checker action

Maker-checker applies to many actions across modules: Staff Member changes, account opening, financing disbursement, reversals, parameter changes, and over-limit cash. Rather than each module building its own pending state, a single `approval` module owns the Approval Request (maker, kind, before and after values, status) and the rules that are the same everywhere: the maker cannot check their own request, nor can the staff member the request is about; a rejection needs a reason; the maker may withdraw a Pending request; and a request expires after a set number of business days. An Approval Request belongs to one tenant (ADR 0008), and only staff of that tenant may check it. Each owning module registers a handler for its kinds of request; the approval module calls it to apply the change once a checker approves, and the owning module decides who may check its kinds. Staff Member changes are the first to use it.

## Considered Options

- **Pending state inside each module.** Simpler for the first case, but the shared rules would be re-implemented, and drift, in five or more modules.
