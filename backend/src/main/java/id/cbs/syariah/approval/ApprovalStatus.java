package id.cbs.syariah.approval;

/** Where an Approval Request stands. Every status but {@link #PENDING} is final. */
enum ApprovalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    WITHDRAWN,
    EXPIRED
}
