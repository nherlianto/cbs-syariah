package id.cbs.syariah.approval;

import id.cbs.syariah.security.StaffUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Optional;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Approval Requests for any staff member of the tenant: each kind decides who may check it, so no role
 * is required here. Requests are made through the endpoints of the modules that own the kinds.
 */
@RestController
@RequestMapping("/api/approvals")
class ApprovalController {

    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_REASON_LENGTH = 500;

    record Rejection(
            @NotBlank @Size(max = MAX_REASON_LENGTH)
                    @Pattern(regexp = "\\P{Cntrl}*", message = "must not contain control characters")
                    String reason) {}

    private final ApprovalDecisions decisions;

    ApprovalController(ApprovalDecisions decisions) {
        this.decisions = decisions;
    }

    @GetMapping
    ApprovalPage list(
            @RequestParam Optional<ApprovalList> list,
            @RequestParam Optional<ApprovalStatus> status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size,
            @AuthenticationPrincipal StaffUser staff) {
        return decisions.list(list, status, page, size, staff);
    }

    @PostMapping("/{id}/approve")
    ApprovalView approve(@PathVariable long id, @AuthenticationPrincipal StaffUser staff) {
        return decisions.approve(id, staff);
    }

    @PostMapping("/{id}/reject")
    ApprovalView reject(@PathVariable long id, @Valid @RequestBody Rejection rejection, @AuthenticationPrincipal StaffUser staff) {
        return decisions.reject(id, rejection.reason(), staff);
    }

    @PostMapping("/{id}/withdraw")
    ApprovalView withdraw(@PathVariable long id, @AuthenticationPrincipal StaffUser staff) {
        return decisions.withdraw(id, staff);
    }
}
