package id.cbs.syariah.ledger;

import id.cbs.syariah.approval.Approvals;
import id.cbs.syariah.approval.NewApprovalRequest;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.security.StaffUser;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Asks for a journal to be reversed. Nothing is posted until someone else approves. */
@Service
class ReversalRequests {

    private final ReversalCheck check;
    private final Approvals approvals;
    private final CurrentTenant currentTenant;

    ReversalRequests(ReversalCheck check, Approvals approvals, CurrentTenant currentTenant) {
        this.check = check;
        this.approvals = approvals;
        this.currentTenant = currentTenant;
    }

    /**
     * Makes the Approval Request and returns its id. It is about the staff member who posted the journal, who
     * therefore may not check it (issue #20, C3). It names no branch, because a journal may lie in several and
     * ACCOUNTING acts on all of them (C1).
     */
    @Transactional
    long request(long number, String reason, StaffUser maker) {
        currentTenant.require();
        var journal = check.requireReversible(number);
        var poster = journal.postedByKind().equals("STAFF") ? journal.postedBy() : null;
        long request = approvals.request(new NewApprovalRequest(ReversalHandler.KIND, JournalInquiry.SUBJECT_TYPE,
                String.valueOf(number), poster, asValues(journal), Map.of(ReversalHandler.REASON, reason)), maker);
        // An earlier request may have been approved while this one waited for it.
        check.requireReversible(number);
        return request;
    }

    /** What the checker sees of the journal. Amounts are text, so that none loses a digit in JSON. */
    private static Map<String, Object> asValues(JournalView journal) {
        var values = new LinkedHashMap<String, Object>();
        values.put("number", journal.number());
        values.put("businessDate", journal.businessDate().toString());
        values.put("transactionType", journal.transactionType());
        values.put("product", journal.product());
        values.put("reference", journal.reference());
        values.put("postedBy", journal.postedBy());
        values.put("postedByKind", journal.postedByKind());
        values.put("lines", journal.lines().stream().map(ReversalRequests::asValues).toList());
        return values;
    }

    private static Map<String, Object> asValues(JournalView.Line line) {
        var values = new LinkedHashMap<String, Object>();
        values.put("lineNumber", line.lineNumber());
        values.put("role", line.role());
        values.put("glAccountCode", line.glAccountCode());
        values.put("glAccountName", line.glAccountName());
        values.put("branchCode", line.branchCode());
        values.put("side", line.side());
        values.put("amount", line.amount().toPlainString());
        return values;
    }
}
