package id.cbs.syariah.security;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

/** Bearer-token login through the real filter chains, converters, and staff validator. */
@WebMvcTest({MeController.class, PlatformMeController.class})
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

    static String bearer(String token) {
        return "Bearer " + token;
    }

    @Test
    void loggedInStaffSeeWhoTheyAre() throws Exception {
        mvc.perform(get("/api/me").header("Authorization", bearer(TOKENS.token(c -> c.claim("realm_access",
                        Map.of("roles", List.of("teller", "supervisor")))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("teller1"))
                .andExpect(jsonPath("$.fullName").value("Dev Teller"))
                .andExpect(jsonPath("$.tenantId").value("ujia"))
                .andExpect(jsonPath("$.branchCode").value("001"))
                .andExpect(jsonPath("$.roles").value(contains("SUPERVISOR", "TELLER")));
    }

    @Test
    void requestsWithoutATokenAreRejected() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")));
        mvc.perform(get("/api/platform/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")));
    }

    @Test
    void tokensWithoutABranchAreRejected() throws Exception {
        mvc.perform(get("/api/me").header("Authorization", bearer(TOKENS.token(c -> c.claims(m -> m.remove("branch"))))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").header("Authorization", bearer(TOKENS.token(c -> c.claim("branch", " ")))))
                .andExpect(status().isUnauthorized());
    }

    // AC1: the tenant claim

    @Test
    void tokensWithoutATenantAreRejected() throws Exception {
        var noTenant = bearer(TOKENS.token(c -> c.claims(m -> m.remove("tenant"))));

        mvc.perform(get("/api/me").header("Authorization", noTenant))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")));
        // Rejected before any handler is chosen, so endpoints that do not exist answer the same way.
        mvc.perform(get("/api/users").header("Authorization", noTenant)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/users").header("Authorization", noTenant)).andExpect(status().isUnauthorized());
    }

    @Test
    void tokensWithABlankOrMalformedTenantAreRejected() throws Exception {
        for (var tenant : List.of("", " ", "UJIA", "uji'a")) {
            mvc.perform(get("/api/me").header("Authorization", bearer(TOKENS.token(c -> c.claim("tenant", tenant)))))
                    .andExpect(status().isUnauthorized());
        }
    }

    /** Platform endpoints do not need a tenant, but a token without one is still not a Platform Operator. */
    @Test
    void platformEndpointsDoNotRejectAMissingTenantButStillRequireThePlatformOperatorRole() throws Exception {
        mvc.perform(get("/api/platform/me")
                        .header("Authorization", bearer(TOKENS.token(c -> c.claims(m -> m.remove("tenant"))))))
                .andExpect(status().isForbidden());
    }

    // AC2: Platform Operators

    @Test
    void platformOperatorsAreAcceptedOnPlatformEndpoints() throws Exception {
        mvc.perform(get("/api/platform/me").header("Authorization", bearer(TOKENS.platformOperatorToken(c -> {}))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("platform.op1"))
                .andExpect(jsonPath("$.fullName").value("Platform Op"))
                .andExpect(jsonPath("$.roles").value(contains("PLATFORM_OPERATOR")))
                .andExpect(jsonPath("$.tenantId").doesNotExist())
                .andExpect(jsonPath("$.branchCode").doesNotExist());
    }

    @Test
    void platformOperatorsAreForbiddenEverywhereElse() throws Exception {
        var operator = bearer(TOKENS.platformOperatorToken(c -> {}));

        mvc.perform(get("/api/me").header("Authorization", operator)).andExpect(status().isForbidden());
        mvc.perform(get("/api/users").header("Authorization", operator)).andExpect(status().isForbidden());
        mvc.perform(get("/api/users/1").header("Authorization", operator)).andExpect(status().isForbidden());
        mvc.perform(post("/api/users").header("Authorization", operator)).andExpect(status().isForbidden());
        mvc.perform(get("/api/platformx").header("Authorization", operator)).andExpect(status().isForbidden());
    }

    @Test
    void tenantStaffAreForbiddenOnPlatformEndpoints() throws Exception {
        for (var role : List.of("hq", "teller", "supervisor", "accounting", "dps", "backoffice")) {
            mvc.perform(get("/api/platform/me")
                            .header("Authorization", bearer(TOKENS.token(c -> c.claim("realm_access", Map.of("roles", List.of(role)))))))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void platformOperatorTokensThatCarryATenantAreRejectedEverywhere() throws Exception {
        var withTenant = bearer(TOKENS.platformOperatorToken(c -> c.claim("tenant", "ujia").claim("branch", "001")));

        mvc.perform(get("/api/platform/me").header("Authorization", withTenant)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").header("Authorization", withTenant)).andExpect(status().isUnauthorized());
    }

    // Token basics

    @Test
    void expiredTokensAreRejected() throws Exception {
        var past = Instant.now().minusSeconds(3600);
        mvc.perform(get("/api/me").header("Authorization", bearer(
                        TOKENS.token(c -> c.issuedAt(past.minusSeconds(300)).expiresAt(past)))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/platform/me").header("Authorization", bearer(
                        TOKENS.platformOperatorToken(c -> c.issuedAt(past.minusSeconds(300)).expiresAt(past)))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokensFromAnotherIssuerAreRejected() throws Exception {
        mvc.perform(get("/api/me").header("Authorization", bearer(TOKENS.token(c -> c.issuer("http://evil.test/realms/cbs")))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/platform/me").header("Authorization", bearer(
                        TOKENS.platformOperatorToken(c -> c.issuer("http://evil.test/realms/cbs")))))
                .andExpect(status().isUnauthorized());
    }
}
