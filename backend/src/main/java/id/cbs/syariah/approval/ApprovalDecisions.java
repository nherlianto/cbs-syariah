package id.cbs.syariah.approval;

import id.cbs.syariah.security.StaffUser;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lists Approval Requests and takes decisions on them. Each decision locks the request's row first, so
 * of two at once the second sees the first's result. A decision on an overdue request expires it
 * instead: that is committed before the refusal is thrown, which is why the transactions are opened
 * here and not by an annotation.
 */
@Service
class ApprovalDecisions {

    private final JooqApprovalRequests requests;
    private final ApprovalHandlers handlers;
    private final ApprovalExpiry expiry;
    private final ApprovalContext context;
    private final TransactionTemplate transaction;

    ApprovalDecisions(JooqApprovalRequests requests, ApprovalHandlers handlers, ApprovalExpiry expiry,
            ApprovalContext context, TransactionTemplate transaction) {
        this.requests = requests;
        this.handlers = handlers;
        this.expiry = expiry;
        this.context = context;
        this.transaction = transaction;
    }

    /** The requests this staff member may check and those they made, or one of the two lists, newest first. Not read-only: it is audited and may expire some. */
    @Transactional
    ApprovalPage list(Optional<ApprovalList> list, Optional<ApprovalStatus> status, int page, int size, StaffUser actor) {
        context.requireInTheirTenant(actor);
        var checkable = handlers.checkableBy(actor);
        expiry.expireOverdueVisibleTo(actor, checkable);
        var result = requests.findPageVisibleTo(actor, checkable, list, status, page, size);
        var criteria = new LinkedHashMap<String, Object>();
        list.ifPresent(l -> criteria.put("list", l.name()));
        status.ifPresent(s -> criteria.put("status", s.name()));
        criteria.put("page", page);
        criteria.put("size", size);
        // The values shown may be a customer's, so the record says which requests were.
        criteria.put("ids", result.content().stream().map(ApprovalView::id).toList());
        context.audit("APPROVAL_REQUEST_LISTED", null, actor, criteria);
        return result;
    }

    /**
     * Applies the change through the kind's handler. The request's status, its audit record and the
     * change commit together. If another system fails, they all roll back, and the failure is recorded
     * on the request, which stays Pending, in a transaction of its own.
     */
    ApprovalView approve(long id, StaffUser checker) {
        try {
            return decide(() -> {
                var request = lock(id, checker);
                requireChecker(request, checker);
                if (isExpired(request, checker)) {
                    return Optional.empty();
                }
                var approved = requests.decide(id, ApprovalStatus.APPROVED, checker.username(), context.now(), null);
                context.audit("APPROVAL_REQUEST_APPROVED", id, checker, Map.of("kind", request.kind(), "maker", request.maker()));
                // Last, because it may call another system.
                handlers.require(request.kind()).apply(request.forHandler(), checker);
                return Optional.of(approved);
            });
        } catch (ApprovalUnavailableException e) {
            transaction.executeWithoutResult(s -> recordFailure(id, checker, e.errorCode()));
            throw e;
        }
    }

    ApprovalView reject(long id, String reason, StaffUser checker) {
        return decide(() -> {
            var request = lock(id, checker);
            requireChecker(request, checker);
            if (isExpired(request, checker)) {
                return Optional.empty();
            }
            var rejected = requests.decide(id, ApprovalStatus.REJECTED, checker.username(), context.now(), reason);
            context.audit("APPROVAL_REQUEST_REJECTED", id, checker,
                    Map.of("kind", request.kind(), "maker", request.maker(), "reason", reason));
            return Optional.of(rejected);
        });
    }

    ApprovalView withdraw(long id, StaffUser maker) {
        return decide(() -> {
            var request = lock(id, maker);
            if (!maker.username().equals(request.maker())) {
                throw new ApprovalNotAllowedException("Only the maker may withdraw an approval request");
            }
            if (isExpired(request, maker)) {
                return Optional.empty();
            }
            var withdrawn = requests.decide(id, ApprovalStatus.WITHDRAWN, maker.username(), context.now(), null);
            context.audit("APPROVAL_REQUEST_WITHDRAWN", id, maker, Map.of("kind", request.kind()));
            return Optional.of(withdrawn);
        });
    }

    /** Runs the decision in a transaction; empty means the request expired instead, which is kept. */
    private ApprovalView decide(Supplier<Optional<StoredRequest>> decision) {
        Optional<StoredRequest> decided = transaction.execute(s -> decision.get());
        return decided.map(ApprovalView::of).orElseThrow(() -> new ApprovalNotPendingException(ApprovalStatus.EXPIRED));
    }

    private StoredRequest lock(long id, StaffUser actor) {
        context.requireInTheirTenant(actor);
        return requests.lock(id, actor).orElseThrow(() -> new ApprovalNotFoundException(id));
    }

    /** The rules of every kind, then the kind's own. Checked before the status, so a refusal says nothing about it. */
    private void requireChecker(StoredRequest request, StaffUser staff) {
        if (staff.username().equals(request.maker())) {
            throw new ApprovalNotAllowedException("The maker may not check their own approval request");
        }
        if (staff.username().equals(request.aboutUsername())) {
            throw new ApprovalNotAllowedException("An approval request may not be checked by the staff member it is about");
        }
        if (!handlers.require(request.kind()).mayCheck(staff)) {
            throw new ApprovalNotAllowedException("You may not check this kind of approval request");
        }
    }

    private boolean isExpired(StoredRequest request, StaffUser actor) {
        if (!request.isPending()) {
            throw new ApprovalNotPendingException(request.status());
        }
        return expiry.expireIfOverdue(request, actor);
    }

    private void recordFailure(long id, StaffUser checker, String errorCode) {
        // It may have been decided by someone else since; the attempt is audited either way.
        if (lock(id, checker).isPending()) {
            requests.recordError(id, errorCode, context.now());
        }
        context.audit("APPROVAL_REQUEST_APPROVAL_FAILED", id, checker, Map.of("error", errorCode));
    }
}
