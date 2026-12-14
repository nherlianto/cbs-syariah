package id.cbs.syariah.security;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Runs test code as an authenticated staff member or Platform Operator, the way the security
 * filter chain would leave the security context after accepting their token.
 */
public final class TestStaff {

    private TestStaff() {}

    public static StaffUser staff(String tenantId, String username, String branchCode, StaffRole... roles) {
        return new StaffUser(username, username, tenantId, branchCode, Set.of(roles));
    }

    public static <T> T callAs(StaffUser staff, Supplier<T> action) {
        var authorities = staff.roles().stream().map(r -> new SimpleGrantedAuthority(r.authority())).toList();
        return callWith(new StaffAuthenticationToken(jwt(staff.username()), staff, authorities), action);
    }

    public static void runAs(StaffUser staff, Runnable action) {
        callAs(staff, () -> {
            action.run();
            return null;
        });
    }

    public static <T> T callAsPlatformOperator(String username, Supplier<T> action) {
        return callWith(new PlatformOperatorAuthenticationToken(jwt(username), new PlatformOperator(username, username)),
                action);
    }

    private static <T> T callWith(Authentication authentication, Supplier<T> action) {
        var previous = SecurityContextHolder.getContext();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        try {
            return action.get();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    private static Jwt jwt(String username) {
        return Jwt.withTokenValue("test")
                .header("alg", "none")
                .claim("preferred_username", username)
                .claim("realm_access", java.util.Map.of("roles", List.of()))
                .build();
    }
}
