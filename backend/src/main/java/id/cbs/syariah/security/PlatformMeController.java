package id.cbs.syariah.security;

import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tells a logged-in Platform Operator who they are. Platform Operators have no tenant or branch. */
@RestController
class PlatformMeController {

    record PlatformMeResponse(String username, String fullName, List<String> roles) {}

    @GetMapping("/api/platform/me")
    PlatformMeResponse me(@AuthenticationPrincipal PlatformOperator operator) {
        return new PlatformMeResponse(operator.username(), operator.fullName(), List.of(StaffRole.PLATFORM_OPERATOR.name()));
    }
}
