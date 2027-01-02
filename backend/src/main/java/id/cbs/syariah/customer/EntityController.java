package id.cbs.syariah.customer;

import id.cbs.syariah.customer.CustomerController.ApprovalRequested;
import id.cbs.syariah.security.StaffUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Registering and changing entities. {@link CustomerController} searches and views them with the individuals. */
@RestController
@RequestMapping("/api/customers/entities")
class EntityController {

    private final EntityChangeRequests changeRequests;

    EntityController(EntityChangeRequests changeRequests) {
        this.changeRequests = changeRequests;
    }

    @PostMapping
    @PreAuthorize(CustomerController.MAKERS)
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApprovalRequested register(@Valid @RequestBody EntitySubmission submission, @AuthenticationPrincipal StaffUser staff) {
        return new ApprovalRequested(changeRequests.requestRegistration(submission, staff));
    }

    @PutMapping("/{cifNumber}")
    @PreAuthorize(CustomerController.MAKERS)
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApprovalRequested change(
            @PathVariable @Pattern(regexp = Customer.CIF_NUMBER, message = Customer.CIF_NUMBER_MESSAGE) String cifNumber,
            @Valid @RequestBody EntitySubmission submission,
            @AuthenticationPrincipal StaffUser staff) {
        return new ApprovalRequested(changeRequests.requestChange(cifNumber, submission, staff));
    }
}
