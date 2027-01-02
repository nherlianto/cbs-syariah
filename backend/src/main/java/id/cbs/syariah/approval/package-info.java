/**
 * Maker-checker approval for every module (ADR 0011). A module that owns a sensitive action asks for
 * it through {@link id.cbs.syariah.approval.Approvals}, and registers one
 * {@link id.cbs.syariah.approval.ApprovalHandler} per kind, which applies the change once a checker
 * approves. This module owns the Approval Request and the rules that are the same for every kind: who
 * may not check, which branch's staff may see it, one Pending request per subject, reasons,
 * withdrawal, expiry and audit. It depends on no module that owns a kind. Staff work with requests through {@code /api/approvals}.
 */
package id.cbs.syariah.approval;
