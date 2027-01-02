package id.cbs.syariah.ledger;

import id.cbs.syariah.branch.Branches;
import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.security.CurrentStaff;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.security.SystemActor;
import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Posts journals for the tenant of the acting staff member, or of EOD (ADR 0003, ADR 0013). The tenant is never
 * passed in: the caller's transaction is scoped to it, and row-level security keeps every other
 * tenant's templates, journals and counter out of reach.
 *
 * <p>Everything that can reject a posting is checked before anything is written. A rejection also
 * marks the caller's transaction rollback-only, so the caller's subledger change cannot commit
 * without its journal even if the caller catches the exception.
 */
@Service
class PostingService implements Ledger {

    private final JooqJournalTemplates templates;
    private final JooqJournals journals;
    private final Branches branches;
    private final BusinessDates businessDates;
    private final ClosingDay closingDay;
    private final Clock clock;
    private final CurrentTenant currentTenant;

    PostingService(JooqJournalTemplates templates, JooqJournals journals, Branches branches, BusinessDates businessDates,
            ClosingDay closingDay, Clock clock, CurrentTenant currentTenant) {
        this.templates = templates;
        this.journals = journals;
        this.branches = branches;
        this.businessDates = businessDates;
        this.closingDay = closingDay;
        this.clock = clock;
        this.currentTenant = currentTenant;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PostedJournal post(Posting posting) {
        currentTenant.require();
        var systemActor = SystemActor.find();
        var postedBy = systemActor.map(SystemActor::name).orElseGet(() -> CurrentStaff.get().username());
        var posted = alreadyPosted(posting);
        if (posted.isPresent()) {
            return posted.get();
        }
        for (var amount : posting.amounts()) {
            if (amount.amount().isNegative() || amount.amount().isZero()) {
                throw new PostingRejectedException("The amount in role " + amount.role() + " is not positive");
            }
        }
        var today = businessDates.today();
        var template = templates.inForce(posting.transactionType(), posting.product(), today)
                .orElseThrow(() -> new PostingRejectedException("No journal template for " + posting.transactionType() + " "
                        + posting.product() + " is in force on " + today));
        var branchCodes = new LinkedHashSet<String>();
        posting.amounts().forEach(amount -> branchCodes.add(amount.branchCode()));
        for (var branchCode : branchCodes) {
            if (!branches.exists(branchCode)) {
                throw new PostingRejectedException("Branch " + branchCode + " is not a branch of this tenant");
            }
        }
        var lines = JournalLines.build(template, templates.rakAccount(), posting.amounts());

        // From here the tenant's counter is held until the caller's transaction ends.
        long lastNumber = journals.lockCounter();
        // A concurrent posting with the same key may have committed while this one waited for the counter.
        posted = alreadyPosted(posting);
        if (posted.isPresent()) {
            return posted.get();
        }
        // EOD takes the counter before it starts, so what is read now holds until this transaction ends.
        var day = closingDay.current();
        if (!day.date().equals(today) || (day.eodRunning() && systemActor.isEmpty())) {
            throw new PostingsHeldException();
        }
        if (systemActor.isPresent() && !day.eodRunning()) {
            throw new PostingRejectedException("The system posts only while EOD runs");
        }
        long number = lastNumber + 1;
        journals.insert(new JooqJournals.NewJournal(number, today, clock.instant(), template, posting.idempotencyKey(),
                posting.reference(), postedBy, systemActor.isPresent(), lines));
        return new PostedJournal(number, false);
    }

    /**
     * The journal already posted with this posting's key, when the posting is a retry of it: the same
     * transaction type, product and reference, and the same amounts by role and branch, in order.
     */
    private Optional<PostedJournal> alreadyPosted(Posting posting) {
        return journals.findByIdempotencyKey(posting.idempotencyKey()).map(journal -> {
            if (!journal.transactionType().equals(posting.transactionType().code())
                    || !journal.product().equals(posting.product())
                    || !journal.reference().equals(posting.reference())
                    || !sameAmounts(journal.lines(), posting.amounts())) {
                throw new PostingRejectedException(
                        "The idempotency key was already used for a different posting, journal " + journal.number());
            }
            return new PostedJournal(journal.number(), true);
        });
    }

    /**
     * The journal's lines from the caller match the amounts, in order. Lines the ledger added are left out by
     * their flag, not their role, since a caller may post a RAK role of its own.
     */
    private static boolean sameAmounts(List<JooqJournals.PostedLine> lines, List<PostingAmount> amounts) {
        var callers = lines.stream().filter(line -> !line.addedByLedger()).toList();
        if (callers.size() != amounts.size()) {
            return false;
        }
        for (int i = 0; i < amounts.size(); i++) {
            var line = callers.get(i);
            var amount = amounts.get(i);
            if (!line.role().equals(amount.role()) || !line.branchCode().equals(amount.branchCode())
                    || line.amount().compareTo(amount.amount().amount()) != 0) {
                return false;
            }
        }
        return true;
    }
}
