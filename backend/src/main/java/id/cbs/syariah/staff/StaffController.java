package id.cbs.syariah.staff;

import id.cbs.syariah.security.StaffUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.Optional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * HQ maintains the staff directory. {@link HqOnlyInterceptor} enforces the role before request
 * validation; {@code @PreAuthorize} stays as a second check on the methods themselves.
 */
@RestController
@RequestMapping("/api/users")
@PreAuthorize("hasRole('HQ')")
class StaffController {

    record CreatedResponse(long id) {}

    private final StaffDirectory directory;

    StaffController(StaffDirectory directory) {
        this.directory = directory;
    }

    @PostMapping
    ResponseEntity<CreatedResponse> create(
            @Valid @RequestBody NewStaffMember request, @AuthenticationPrincipal StaffUser staff) {
        long id = directory.create(request, staff);
        var location = ServletUriComponentsBuilder.fromCurrentRequestUri().path("/{id}").buildAndExpand(id).toUri();
        return ResponseEntity.created(location).body(new CreatedResponse(id));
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
    StaffMember update(
            @PathVariable long id,
            @Valid @RequestBody StaffMemberChanges changes,
            @AuthenticationPrincipal StaffUser staff) {
        return directory.update(id, changes, staff);
    }
}
