package id.cbs.syariah.ledger;

import id.cbs.syariah.security.StaffUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Asks for a journal to be reversed: 202 with the Approval Request's id. The roles are enforced before the body
 * is read by {@link ReversalWebConfig}; {@code @PreAuthorize} stays as a second check.
 */
@RestController
@PreAuthorize("hasAnyRole('ACCOUNTING', 'HQ')")
class ReversalController {

    static final String PATH = "/api/journals/{number}/reversals";
    static final int MAX_REASON_LENGTH = 500;

    /** No control characters, nor the marks that turn text around, with which a reason could read differently to the checker. */
    static final String PLAIN_TEXT = "[^\\p{Cc}\\x{202A}-\\x{202E}\\x{2066}-\\x{2069}]*";

    record Reversal(
            @NotBlank @Size(max = MAX_REASON_LENGTH)
                    @Pattern(regexp = PLAIN_TEXT, message = "must not contain control characters")
                    String reason) {}

    record ApprovalRequested(long approvalRequestId) {}

    private final ReversalRequests requests;

    ReversalController(ReversalRequests requests) {
        this.requests = requests;
    }

    @PostMapping(PATH)
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApprovalRequested request(@PathVariable long number, @Valid @RequestBody Reversal reversal,
            @AuthenticationPrincipal StaffUser staff) {
        return new ApprovalRequested(requests.request(number, reversal.reason(), staff));
    }
}
