package id.cbs.syariah.staff;

import id.cbs.syariah.security.PlatformOperator;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Onboarding: the Platform Operator creates a tenant's first two HQ Staff Members, without
 * approval, and is refused (409) once the tenant has any (ADR 0012). Only the platform filter chain
 * reaches it, which admits only Platform Operators.
 */
@RestController
@PreAuthorize("hasRole('PLATFORM_OPERATOR')")
class PlatformStaffController {

    record HqStaffRequest(
            @NotNull @Size(min = StaffDirectory.FIRST_HQ_STAFF, max = StaffDirectory.FIRST_HQ_STAFF)
                    List<@Valid @NotNull NewStaffMember> members) {}

    /** Ids and usernames only: the Platform Operator needs no more of the tenant's data. */
    record CreatedMember(long id, String username) {}

    record HqStaffResponse(List<CreatedMember> members) {}

    private final HqStaffOnboarding onboarding;

    PlatformStaffController(HqStaffOnboarding onboarding) {
        this.onboarding = onboarding;
    }

    @PostMapping("/api/platform/tenants/{code}/hq-staff")
    @ResponseStatus(HttpStatus.CREATED)
    HqStaffResponse create(
            @PathVariable String code,
            @Valid @RequestBody HqStaffRequest request,
            @AuthenticationPrincipal PlatformOperator operator) {
        var created = onboarding.createFirstHqStaff(code, request.members(), operator);
        return new HqStaffResponse(created.stream().map(m -> new CreatedMember(m.id(), m.username())).toList());
    }
}
