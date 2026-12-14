package id.cbs.syariah.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class StaffJwtConverterTests {

    final TestTokens tokens = new TestTokens();
    final StaffJwtConverter tenantEndpoints = StaffJwtConverter.forTenantEndpoints();
    final StaffJwtConverter platformEndpoints = StaffJwtConverter.forPlatformEndpoints();

    @Test
    void mapsTokenToStaffUserWithTheirTenant() {
        var auth = tenantEndpoints.convert(tokens.jwt(c -> {}));

        assertThat(auth).isInstanceOf(StaffAuthenticationToken.class);
        assertThat(auth.getPrincipal())
                .isEqualTo(new StaffUser("teller1", "Dev Teller", "ujia", "001", Set.of(StaffRole.TELLER)));
        assertThat(auth.getName()).isEqualTo("teller1");
    }

    @Test
    void grantsAuthoritiesOnlyForKnownStaffRoles() {
        var auth = tenantEndpoints.convert(tokens.jwt(c -> c.claim("realm_access",
                Map.of("roles", List.of("supervisor", "hq", "offline_access", "uma_authorization")))));

        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_SUPERVISOR", "ROLE_HQ");
    }

    @Test
    void hasNoRolesWhenRealmAccessIsMissing() {
        var auth = (StaffAuthenticationToken) tenantEndpoints.convert(tokens.jwt(c -> c.claims(claims -> claims.remove("realm_access"))));

        assertThat(auth.staffUser().roles()).isEmpty();
        assertThat(auth.getAuthorities()).isEmpty();
    }

    @Test
    void fallsBackToUsernameWhenNameIsMissing() {
        var auth = (StaffAuthenticationToken) tenantEndpoints.convert(tokens.jwt(c -> c.claims(claims -> claims.remove("name"))));

        assertThat(auth.staffUser().fullName()).isEqualTo("teller1");
    }

    @Test
    void tenantEndpointsRejectStaffTokensWithoutATenant() {
        var noTenant = tokens.jwt(c -> c.claims(m -> m.remove("tenant")));
        var blankTenant = tokens.jwt(c -> c.claim("tenant", " "));

        assertThatThrownBy(() -> tenantEndpoints.convert(noTenant)).isInstanceOf(InvalidBearerTokenException.class);
        assertThatThrownBy(() -> tenantEndpoints.convert(blankTenant)).isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void tenantEndpointsRejectStaffTokensWithoutABranch() {
        var noBranch = tokens.jwt(c -> c.claims(m -> m.remove("branch")));

        assertThatThrownBy(() -> tenantEndpoints.convert(noBranch)).isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void platformOperatorsBecomeAPlatformOperatorPrincipalWithOnlyTheirRole() {
        var jwt = tokens.platformOperatorJwt(c -> c.claim("realm_access",
                Map.of("roles", List.of("platform_operator", "hq", "teller"))));

        for (var converter : List.of(tenantEndpoints, platformEndpoints)) {
            var auth = converter.convert(jwt);
            assertThat(auth).isInstanceOf(PlatformOperatorAuthenticationToken.class);
            assertThat(auth.getPrincipal()).isEqualTo(new PlatformOperator("platform.op1", "Platform Op"));
            assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                    .containsExactly("ROLE_PLATFORM_OPERATOR");
        }
    }

    @Test
    void platformEndpointsGiveTenantStaffNoAuthorities() {
        var auth = platformEndpoints.convert(tokens.jwt(c -> c.claim("realm_access", Map.of("roles", List.of("hq")))));

        assertThat(auth).isExactlyInstanceOf(JwtAuthenticationToken.class);
        assertThat(auth.getAuthorities()).isEmpty();
    }

    @Test
    void platformEndpointsDoNotRequireATenant() {
        var auth = platformEndpoints.convert(tokens.jwt(c -> c.claims(m -> m.remove("tenant"))));

        assertThat(auth).isExactlyInstanceOf(JwtAuthenticationToken.class);
        assertThat(auth.getAuthorities()).isEmpty();
    }
}
