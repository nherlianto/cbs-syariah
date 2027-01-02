package id.cbs.syariah.deposit;

import id.cbs.syariah.security.StaffUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Accounts, for branch staff and HQ. Opening one only makes an Approval Request. There is deliberately no endpoint
 * that moves cash: that belongs to the teller module, through {@link TabunganCash}.
 */
@RestController
@RequestMapping("/api/tabungan")
class TabunganController {

    private static final String READERS = "hasAnyRole('TELLER', 'BACKOFFICE', 'SUPERVISOR', 'HQ')";

    private final OpeningRequests requests;
    private final TabunganInquiry inquiry;

    TabunganController(OpeningRequests requests, TabunganInquiry inquiry) {
        this.requests = requests;
        this.inquiry = inquiry;
    }

    // Not found is thrown here, after the transaction committed, so that the audit record of the attempt stays.

    @PostMapping
    @PreAuthorize("hasAnyRole('TELLER', 'BACKOFFICE')")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApprovalRequested open(@Valid @RequestBody OpeningSubmission submission, @AuthenticationPrincipal StaffUser staff) {
        return new ApprovalRequested(requests.request(submission, staff).orElseThrow(TabunganNotFoundException::new));
    }

    @GetMapping
    @PreAuthorize(READERS)
    List<AccountSummary> ofCustomer(
            @RequestParam @Pattern(regexp = OpeningSubmission.CIF_NUMBER, message = OpeningSubmission.CIF_NUMBER_MESSAGE) String cifNumber,
            @AuthenticationPrincipal StaffUser staff) {
        return inquiry.ofCustomer(cifNumber, staff).orElseThrow(TabunganNotFoundException::new);
    }

    /** {@code from} and {@code to} limit the movements by business date, both inclusive. */
    @GetMapping("/{accountNumber}")
    @PreAuthorize(READERS)
    AccountView view(
            @PathVariable @Pattern(regexp = AccountNumbers.PATTERN, message = AccountNumbers.MESSAGE) String accountNumber,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(TabunganInquiry.MAX_PAGE_SIZE) int size,
            @AuthenticationPrincipal StaffUser staff) {
        return inquiry.view(accountNumber, from, to, page, size, staff).orElseThrow(TabunganNotFoundException::new);
    }
}
