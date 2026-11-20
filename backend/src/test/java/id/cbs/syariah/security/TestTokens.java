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

    /** A token for {@code teller1} at branch 001, adjusted by {@code customizer}. */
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
                .claim("branch", "001")
                .claim("realm_access", Map.of("roles", List.of("teller", "default-roles-cbs")));
        customizer.accept(claims);
        var header = JwsHeader.with(SignatureAlgorithm.RS256).keyId("test").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    Jwt jwt(Consumer<JwtClaimsSet.Builder> customizer) {
        return decoder().decode(token(customizer));
    }
}
