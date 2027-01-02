package id.cbs.syariah.customer;

import id.cbs.syariah.security.StaffUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customers, for branch staff and HQ. A registration or change only makes an Approval Request, answered
 * with 202 and its id, and decided through {@code /api/approvals}. A search is a POST, so that no NIK or
 * name ends up in a URL.
 */
@RestController
@RequestMapping("/api/customers")
class CustomerController {

    private static final String MAKERS = "hasAnyRole('TELLER', 'BACKOFFICE')";
    private static final String READERS = "hasAnyRole('TELLER', 'BACKOFFICE', 'SUPERVISOR', 'HQ')";

    record ApprovalRequested(long approvalRequestId) {}

    private final CustomerChangeRequests changeRequests;
    private final CustomerRegister register;

    CustomerController(CustomerChangeRequests changeRequests, CustomerRegister register) {
        this.changeRequests = changeRequests;
        this.register = register;
    }

    @PostMapping
    @PreAuthorize(MAKERS)
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApprovalRequested register(@Valid @RequestBody CustomerSubmission submission, @AuthenticationPrincipal StaffUser staff) {
        return new ApprovalRequested(changeRequests.requestRegistration(submission, staff));
    }

    @PutMapping("/{cifNumber}")
    @PreAuthorize(MAKERS)
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApprovalRequested change(
            @PathVariable @Pattern(regexp = Customer.CIF_NUMBER, message = Customer.CIF_NUMBER_MESSAGE) String cifNumber,
            @Valid @RequestBody CustomerSubmission submission,
            @AuthenticationPrincipal StaffUser staff) {
        return new ApprovalRequested(changeRequests.requestChange(cifNumber, submission, staff));
    }

    @PostMapping("/search")
    @PreAuthorize(READERS)
    CustomerPage search(
            @Valid @RequestBody CustomerSearch search,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(CustomerRegister.MAX_PAGE_SIZE) int size,
            @AuthenticationPrincipal StaffUser staff) {
        return register.search(search, page, size, staff);
    }

    @GetMapping("/{cifNumber}")
    @PreAuthorize(READERS)
    Customer view(
            @PathVariable @Pattern(regexp = Customer.CIF_NUMBER, message = Customer.CIF_NUMBER_MESSAGE) String cifNumber,
            @AuthenticationPrincipal StaffUser staff) {
        // Thrown after the view's transaction committed, so the audit record of the attempt stays.
        return register.view(cifNumber, staff).orElseThrow(CustomerNotFoundException::new);
    }
}
