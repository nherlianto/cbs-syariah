package id.cbs.syariah.security;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Signs Keycloak-shaped access tokens with a throwaway key, for tests. */
final class TestTokens {

    static final String ISSUER = "http://keycloak.test/realms/cbs";
    static final String TENANT = "ujia";

    private final RSAKey key;
    private final NimbusJwtEncoder encoder;

    TestTokens() {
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

    /** A token for {@code teller1} of tenant {@value #TENANT} at branch 001, adjusted by {@code customizer}. */
    String token(Consumer<JwtClaimsSet.Builder> customizer) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject("6b1d2f0e-0000-0000-0000-000000000001")
                .audience(List.of("cbs-api"))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim("preferred_username", "teller1")
                .claim("name", "Dev Teller")
                .claim("tenant", TENANT)
                .claim("branch", "001")
                .claim("realm_access", Map.of("roles", List.of("teller", "default-roles-cbs")));
        customizer.accept(claims);
        var header = JwsHeader.with(SignatureAlgorithm.RS256).keyId("test").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    /** A Platform Operator's token: the platform_operator role and no tenant or branch claim. */
    String platformOperatorToken(Consumer<JwtClaimsSet.Builder> customizer) {
        return token(c -> {
            c.claim("preferred_username", "platform.op1").claim("name", "Platform Op");
            c.claims(m -> {
                m.remove("tenant");
                m.remove("branch");
            });
            c.claim("realm_access", Map.of("roles", List.of("platform_operator", "default-roles-cbs")));
            customizer.accept(c);
        });
    }

    Jwt jwt(Consumer<JwtClaimsSet.Builder> customizer) {
        return decoder().decode(token(customizer));
    }

    Jwt platformOperatorJwt(Consumer<JwtClaimsSet.Builder> customizer) {
        return decoder().decode(platformOperatorToken(customizer));
    }
}
