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
 * test helper, which is package-private there. Other modules' API tests use this one.
 */
public final class StaffTokens {

    public static final String ISSUER = "http://keycloak.test/realms/cbs";

    private final RSAKey key;
    private final NimbusJwtEncoder encoder;

    public StaffTokens() {
        try {
            key = new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }

    public NimbusJwtDecoder decoder() {
        try {
            return NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).build();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A bearer header value for a synthetic staff member of {@code tenant} at {@code branch} with the given realm roles. */
    public String bearer(String tenant, String username, String branch, String... realmRoles) {
        return bearerForAudience("cbs-api", tenant, username, branch, realmRoles);
    }

    /** Like {@link #bearer} but issued for another audience. A {@code null} tenant leaves the claim out. */
    public String bearerForAudience(String audience, String tenant, String username, String branch, String... realmRoles) {
        var claims = claims(audience, username, realmRoles).claim("branch", branch);
        if (tenant != null) {
            claims.claim("tenant", tenant);
        }
        return sign(claims.build());
    }

    /** A Platform Operator: the platform_operator role and no tenant or branch claim. */
    public String platformOperatorBearer(String username) {
        return sign(claims("cbs-api", username, "platform_operator").build());
    }

    private static JwtClaimsSet.Builder claims(String audience, String username, String... realmRoles) {
        var now = Instant.now();
        return JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject("00000000-0000-0000-0000-" + String.format("%012d", Math.abs(username.hashCode())))
                .audience(List.of(audience))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim("preferred_username", username)
                .claim("name", "Staf Uji")
                .claim("realm_access", Map.of("roles", List.of(realmRoles)));
    }

    private String sign(JwtClaimsSet claims) {
        var header = JwsHeader.with(SignatureAlgorithm.RS256).keyId("test").build();
        return "Bearer " + encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
