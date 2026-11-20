package id.cbs.syariah.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.test.web.servlet.MockMvc;

/** Bearer-token login through the real filter chain, converter, and staff validator. */
@WebMvcTest(MeController.class)
@Import({SecurityConfig.class, StaffLoginTests.Tokens.class})
class StaffLoginTests {

    static final TestTokens TOKENS = new TestTokens();

    @TestConfiguration
    static class Tokens {
        /** Stands in for Boot's issuer-uri decoder: same default checks plus the staff validator bean. */
        @Bean
        JwtDecoder jwtDecoder(List<OAuth2TokenValidator<Jwt>> staffValidators) {
            var decoder = TOKENS.decoder();
            var validators = new java.util.ArrayList<OAuth2TokenValidator<Jwt>>(staffValidators);
            validators.add(JwtValidators.createDefaultWithIssuer(TestTokens.ISSUER));
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
            return decoder;
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void loggedInStaffSeeWhoTheyAre() throws Exception {
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + TOKENS.token(c -> c.claim("realm_access",
                        Map.of("roles", List.of("teller", "supervisor"))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("teller1"))
                .andExpect(jsonPath("$.fullName").value("Dev Teller"))
                .andExpect(jsonPath("$.branchCode").value("001"))
                .andExpect(jsonPath("$.roles").value(org.hamcrest.Matchers.contains("SUPERVISOR", "TELLER")));
    }

    @Test
    void requestsWithoutATokenAreRejected() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", org.hamcrest.Matchers.startsWith("Bearer")));
    }

    @Test
    void tokensWithoutABranchAreRejected() throws Exception {
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + TOKENS.token(c -> c.claims(m -> m.remove("branch")))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokensAreRejected() throws Exception {
        var past = Instant.now().minusSeconds(3600);
        mvc.perform(get("/api/me").header("Authorization", "Bearer "
                        + TOKENS.token(c -> c.issuedAt(past.minusSeconds(300)).expiresAt(past))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokensFromAnotherIssuerAreRejected() throws Exception {
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + TOKENS.token(c -> c.issuer("http://evil.test/realms/cbs"))))
                .andExpect(status().isUnauthorized());
    }
}
