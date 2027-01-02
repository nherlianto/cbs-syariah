# Business date advanced only by EOD

All accounting runs on a business date held by the system, not the wall clock; it advances only when the EOD pipeline (Spring Batch) completes. EOD performs accruals, kolektibilitas and PPAP, deposito maturity and rollover, and month-end distributions, and must be idempotent and restartable without skipping or double-processing a date. Customer transactions are held while EOD runs, and teller sessions must be closed before it starts. Code reads "today" from the business-date service, never from `LocalDate.now()`.

_Amended by ADR 0008: the business date and EOD run per tenant._

_Amended by issue #21:_

- _HQ names the next business date, 1 to 14 days later, and another HQ Staff Member approves (ADR 0011). There is no holiday calendar._
- _A run writes the GL snapshot, compares the control accounts, and opens the next date. Accruals, maturities and distributions join as steps with their products, and the teller module adds its check on sessions._
- _Postings are held from the start of a run until it ends. After a failed run they resume on the same date, and the next run needs a new approval and repeats every step. A run whose process died keeps postings held until a new run replaces it._
- _The date lives in the `businessdate` module, which everything may read and only `eod` moves._
