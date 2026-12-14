package id.cbs.syariah.security;

import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tells the back office who is logged in, so it can show the user, branch, and role-specific menus. */
@RestController
class MeController {

    record MeResponse(String username, String fullName, String tenantId, String branchCode, List<String> roles) {}

    @GetMapping("/api/me")
    MeResponse me(@AuthenticationPrincipal StaffUser staff) {
        var roles = staff.roles().stream().map(Enum::name).sorted().toList();
        return new MeResponse(staff.username(), staff.fullName(), staff.tenantId(), staff.branchCode(), roles);
    }
}
