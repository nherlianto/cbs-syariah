package id.cbs.syariah.ledger;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A posted journal as {@code GET /api/journals} returns it, with only the lines the caller may see.
 *
 * @param postedByKind {@code STAFF}, or {@code SYSTEM} for a journal EOD posted
 * @param reverses the number of the journal this one reverses, or {@code null}
 * @param reversedBy the number of the journal that reverses this one, or {@code null}
 * @param lines in line number order; for branch staff only their own branch's lines
 */
record JournalView(
        long number,
        LocalDate businessDate,
        Instant postedAt,
        String transactionType,
        String product,
        int templateVersion,
        String reference,
        String postedBy,
        String postedByKind,
        Long reverses,
        Long reversedBy,
        List<Line> lines) {

    JournalView {
        lines = List.copyOf(lines);
    }

    JournalView withLines(List<Line> visibleLines) {
        return new JournalView(number, businessDate, postedAt, transactionType, product, templateVersion, reference, postedBy,
                postedByKind, reverses, reversedBy, visibleLines);
    }

    /**
     * One journal line.
     *
     * @param amount the exact amount as text, e.g. {@code "1500000.00"}, so no JSON reader loses a digit
     */
    record Line(
            int lineNumber,
            String role,
            String glAccountCode,
            String glAccountName,
            String branchCode,
            String side,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount) {}
}
