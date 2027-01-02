package id.cbs.syariah.eod;

import id.cbs.syariah.security.StaffUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * EOD for HQ. Asking for a run only makes an Approval Request, answered with 202 and its id. The role is
 * enforced before validation by {@link EodWebConfig}; {@code @PreAuthorize} stays as a second check.
 */
@RestController
@RequestMapping("/api/eod")
@PreAuthorize("hasRole('HQ')")
class EodController {

    static final int MAX_PAGE_SIZE = 100;

    record RunRequest(@NotNull LocalDate businessDate, @NotNull LocalDate nextBusinessDate) {}

    record ApprovalRequested(long approvalRequestId) {}

    private final EodRequests requests;

    EodController(EodRequests requests) {
        this.requests = requests;
    }

    @PostMapping("/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApprovalRequested request(@Valid @RequestBody RunRequest run, @AuthenticationPrincipal StaffUser staff) {
        return new ApprovalRequested(requests.request(run.businessDate(), run.nextBusinessDate(), staff));
    }

    @GetMapping
    EodOverview overview(@AuthenticationPrincipal StaffUser staff) {
        return requests.overview(staff);
    }

    @GetMapping("/runs")
    EodRunPage list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size,
            @AuthenticationPrincipal StaffUser staff) {
        return requests.list(page, size, staff);
    }
}
