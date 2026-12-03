package id.cbs.syariah.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;

class StaffJwtConverterTests {

    final TestTokens tokens = new TestTokens();
    final StaffJwtConverter converter = new StaffJwtConverter();

    @Test
    void mapsTokenToStaffUser() {
        var auth = converter.convert(tokens.jwt(c -> {}));

        assertThat(auth.getPrincipal())
                .isEqualTo(new StaffUser("teller1", "Dev Teller", "001", java.util.Set.of(StaffRole.TELLER)));
        assertThat(auth.getName()).isEqualTo("teller1");
    }

    @Test
    void grantsAuthoritiesOnlyForKnownStaffRoles() {
        var auth = converter.convert(tokens.jwt(c -> c.claim("realm_access",
                Map.of("roles", List.of("supervisor", "hq", "offline_access", "uma_authorization")))));

        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_SUPERVISOR", "ROLE_HQ");
    }

    @Test
    void hasNoRolesWhenRealmAccessIsMissing() {
        var auth = converter.convert(tokens.jwt(c -> c.claims(claims -> claims.remove("realm_access"))));

        assertThat(auth.getPrincipal().roles()).isEmpty();
        assertThat(auth.getAuthorities()).isEmpty();
    }

    @Test
    void fallsBackToUsernameWhenNameIsMissing() {
        var auth = converter.convert(tokens.jwt(c -> c.claims(claims -> claims.remove("name"))));

        assertThat(auth.getPrincipal().fullName()).isEqualTo("teller1");
    }
}
