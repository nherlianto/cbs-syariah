package id.cbs.syariah.security;

import static org.assertj.core.api.Assertions.assertThat;

import id.cbs.syariah.TestDatabase;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Errors are rendered by a second, ERROR dispatch to /error inside the servlet container, which
 * MockMvc does not perform. These requests go through a real server so that dispatch runs through
 * the security filter chains too: the caller must get the real error status, not a 403 from the
 * chain that /error happens to fall under.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(ErrorDispatchTests.Tokens.class)
class ErrorDispatchTests {

    static final TestTokens TOKENS = new TestTokens();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @TestConfiguration
    static class Tokens {
        @Bean
        JwtDecoder jwtDecoder(List<OAuth2TokenValidator<Jwt>> staffValidators) {
            var decoder = TOKENS.decoder();
            var validators = new ArrayList<OAuth2TokenValidator<Jwt>>(staffValidators);
            validators.add(JwtValidators.createDefaultWithIssuer(TestTokens.ISSUER));
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
            return decoder;
        }
    }

    @Value("${local.server.port}")
    int port;

    final HttpClient http = HttpClient.newHttpClient();

    int get(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void aPlatformOperatorGetsNotFoundForAnUnknownPlatformPath() throws Exception {
        assertThat(get("/api/platform/does-not-exist", TOKENS.platformOperatorToken(c -> {}))).isEqualTo(404);
    }

    @Test
    void tenantStaffGetNotFoundForAnUnknownPath() throws Exception {
        assertThat(get("/api/does-not-exist", TOKENS.token(c -> {}))).isEqualTo(404);
    }

    @Test
    void anUnauthenticatedCallerStillGetsUnauthorizedRatherThanLearningWhichPathsExist() throws Exception {
        assertThat(get("/api/does-not-exist", null)).isEqualTo(401);
        assertThat(get("/api/platform/does-not-exist", null)).isEqualTo(401);
    }

    @Test
    void callersStillCannotCrossBetweenTheTwoChains() throws Exception {
        assertThat(get("/api/me", TOKENS.platformOperatorToken(c -> {}))).isEqualTo(403);
        assertThat(get("/api/platform/me", TOKENS.token(c -> {}))).isEqualTo(403);
    }
}
