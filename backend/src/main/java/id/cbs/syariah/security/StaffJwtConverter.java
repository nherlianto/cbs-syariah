package id.cbs.syariah.security;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Turns a Keycloak access token into an authentication.
 *
 * <p>Roles come from {@code realm_access.roles}; the tenant and branch from the {@code tenant} and
 * {@code branch} claims. A token with the {@code platform_operator} role becomes a
 * {@link PlatformOperatorAuthenticationToken} whatever the endpoint; {@link StaffTokenValidator}
 * has already made sure such a token carries no tenant or branch. Any other token:
 * <ul>
 *   <li>on tenant endpoints becomes a {@link StaffAuthenticationToken}, and is rejected as an
 *       invalid token (401) when it has no tenant or no branch;</li>
 *   <li>on platform endpoints becomes a plain authentication with no authorities, so it is
 *       forbidden there (403) whether or not it has a tenant.</li>
 * </ul>
 */
final class StaffJwtConverter implements Converter<Jwt, JwtAuthenticationToken> {

    static final String TENANT_CLAIM = "tenant";
    static final String BRANCH_CLAIM = "branch";

    private final boolean tenantEndpoints;

    private StaffJwtConverter(boolean tenantEndpoints) {
        this.tenantEndpoints = tenantEndpoints;
    }

    /** For every endpoint except {@code /api/platform/**}: callers must be staff of a tenant. */
    static StaffJwtConverter forTenantEndpoints() {
        return new StaffJwtConverter(true);
    }

    /** For {@code /api/platform/**}: only Platform Operators get an authority. */
    static StaffJwtConverter forPlatformEndpoints() {
        return new StaffJwtConverter(false);
    }

    @Override
    public JwtAuthenticationToken convert(Jwt jwt) {
        String username = jwt.getClaimAsString("preferred_username");
        String fullName = Optional.ofNullable(jwt.getClaimAsString("name")).orElse(username);
        Set<StaffRole> roles = realmRoles(jwt);
        if (roles.contains(StaffRole.PLATFORM_OPERATOR)) {
            return new PlatformOperatorAuthenticationToken(jwt, new PlatformOperator(username, fullName));
        }
        if (!tenantEndpoints) {
            return new JwtAuthenticationToken(jwt, List.of(), username);
        }
        String tenantId = jwt.getClaimAsString(TENANT_CLAIM);
        if (isBlank(tenantId)) {
            throw new InvalidBearerTokenException("The token has no tenant claim; the user belongs to no tenant");
        }
        String branchCode = jwt.getClaimAsString(BRANCH_CLAIM);
        if (isBlank(branchCode)) {
            throw new InvalidBearerTokenException("The token has no branch claim; the user has no branch assigned");
        }
        var staffUser = new StaffUser(username, fullName, tenantId, branchCode, roles);
        var authorities = roles.stream().map(r -> new SimpleGrantedAuthority(r.authority())).toList();
        return new StaffAuthenticationToken(jwt, staffUser, authorities);
    }

    static boolean isPlatformOperator(Jwt jwt) {
        return realmRoles(jwt).contains(StaffRole.PLATFORM_OPERATOR);
    }

    private static Set<StaffRole> realmRoles(Jwt jwt) {
        Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
        if (realmAccess == null || !(realmAccess.get("roles") instanceof Collection<?> names)) {
            return Set.of();
        }
        Set<StaffRole> roles = EnumSet.noneOf(StaffRole.class);
        for (Object name : List.copyOf(names)) {
            StaffRole.fromRealmRole(String.valueOf(name)).ifPresent(roles::add);
        }
        return roles;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
