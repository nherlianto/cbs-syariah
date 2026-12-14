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

/**
 * Turns a Keycloak access token into a {@link StaffAuthenticationToken}.
 *
 * <p>Roles come from {@code realm_access.roles}; the branch comes from the {@code branch} claim.
 * Tokens without a branch are rejected by {@link StaffTokenValidator} before they reach here.
 */
final class StaffJwtConverter implements Converter<Jwt, StaffAuthenticationToken> {

    static final String BRANCH_CLAIM = "branch";

    @Override
    public StaffAuthenticationToken convert(Jwt jwt) {
        Set<StaffRole> roles = realmRoles(jwt);
        var staffUser = new StaffUser(
                jwt.getClaimAsString("preferred_username"),
                Optional.ofNullable(jwt.getClaimAsString("name")).orElse(jwt.getClaimAsString("preferred_username")),
                jwt.getClaimAsString(BRANCH_CLAIM),
                roles);
        var authorities = roles.stream().map(r -> new SimpleGrantedAuthority(r.authority())).toList();
        return new StaffAuthenticationToken(jwt, staffUser, authorities);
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
}
