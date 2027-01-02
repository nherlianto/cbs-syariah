package id.cbs.syariah.ledger;

import id.cbs.syariah.security.StaffUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Journal inquiry for any staff member of the tenant, limited to their own branch's lines unless they
 * hold HQ or ACCOUNTING. There is deliberately no endpoint to post, change or remove a journal:
 * postings come only from product modules through {@link Ledger}, and reversals from an approval
 * ({@link ReversalController}).
 */
@RestController
@RequestMapping("/api/journals")
class JournalController {

    private final JournalInquiry inquiry;

    JournalController(JournalInquiry inquiry) {
        this.inquiry = inquiry;
    }

    /**
     * Journals newest first, optionally within a business date range ({@code from} and {@code to}
     * inclusive, ISO dates), for one reference, or with a line on one GL account.
     */
    @GetMapping
    JournalPage list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String reference,
            @RequestParam(required = false) String glAccount,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(JournalInquiry.MAX_PAGE_SIZE) int size,
            @AuthenticationPrincipal StaffUser staff) {
        return inquiry.list(new JournalQuery(from, to, blankToNull(reference), blankToNull(glAccount)), page, size, staff);
    }

    @GetMapping("/{number}")
    JournalView find(@PathVariable long number, @AuthenticationPrincipal StaffUser staff) {
        // Thrown after the inquiry's transaction committed, so the audit record of the attempt stays.
        return inquiry.find(number, staff).orElseThrow(() -> new JournalNotFoundException(number));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
