package id.cbs.syariah.staff;

import id.cbs.syariah.security.StaffUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.Optional;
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
 * HQ maintains the staff directory. A create or update only makes an Approval Request, answered with
 * 202 and its id; it is applied once another HQ Staff Member approves it. {@link HqOnlyInterceptor} enforces the role before request
 * validation; {@code @PreAuthorize} stays as a second check on the methods themselves.
 */
@RestController
@RequestMapping("/api/users")
@PreAuthorize("hasRole('HQ')")
class StaffController {

    record ApprovalRequested(long approvalRequestId) {}

    private final StaffDirectory directory;
    private final StaffChangeRequests changeRequests;

    StaffController(StaffDirectory directory, StaffChangeRequests changeRequests) {
        this.directory = directory;
        this.changeRequests = changeRequests;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApprovalRequested create(@Valid @RequestBody NewStaffMember request, @AuthenticationPrincipal StaffUser staff) {
        return new ApprovalRequested(changeRequests.requestCreate(request, staff));
    }

    @GetMapping
    StaffPage list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(StaffDirectory.MAX_PAGE_SIZE) int size,
            @RequestParam Optional<StaffStatus> status,
            @AuthenticationPrincipal StaffUser staff) {
        return directory.list(status, page, size, staff);
    }

    @GetMapping("/{id}")
    StaffMember find(@PathVariable long id, @AuthenticationPrincipal StaffUser staff) {
        return directory.find(id, staff);
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApprovalRequested update(
            @PathVariable long id,
            @Valid @RequestBody StaffMemberChanges changes,
            @AuthenticationPrincipal StaffUser staff) {
        return new ApprovalRequested(changeRequests.requestUpdate(id, changes, staff));
    }
}
