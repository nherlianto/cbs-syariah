package id.cbs.syariah.staff;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Signs Keycloak-shaped access tokens with a throwaway key. A copy of the security module's
 * test helper, which is package-private there; the auth module is out of scope for issue #2.
 */
final class StaffTokens {

    static final String ISSUER = "http://keycloak.test/realms/cbs";

    private final RSAKey key;
    private final NimbusJwtEncoder encoder;

    StaffTokens() {
        try {
            key = new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }

    NimbusJwtDecoder decoder() {
        try {
            return NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).build();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A bearer header value for a synthetic staff member at {@code branch} with the given realm roles. */
    String bearer(String username, String branch, String... realmRoles) {
        return bearerForAudience("cbs-api", username, branch, realmRoles);
    }

    /** Like {@link #bearer} but issued for another audience. */
    String bearerForAudience(String audience, String username, String branch, String... realmRoles) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject("00000000-0000-0000-0000-" + String.format("%012d", Math.abs(username.hashCode())))
                .audience(List.of(audience))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim("preferred_username", username)
                .claim("name", "Staf Uji")
                .claim("branch", branch)
                .claim("realm_access", Map.of("roles", List.of(realmRoles)))
                .build();
        var header = JwsHeader.with(SignatureAlgorithm.RS256).keyId("test").build();
        return "Bearer " + encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
