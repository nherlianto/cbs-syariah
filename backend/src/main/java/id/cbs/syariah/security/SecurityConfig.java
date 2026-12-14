package id.cbs.syariah.security;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.SecurityFilterChain;

/**
 * The backend is an OAuth2 resource server. Staff log in to Keycloak from the back office
 * (authorization code + PKCE) and call the API with the access token. Issuer and audience are
 * checked by Spring Boot's auto-configured decoder ({@code spring.security.oauth2.resourceserver.jwt.*}).
 *
 * <p>Two filter chains split the API by who may call it (ADR 0008, ADR 0012):
 * <ul>
 *   <li>{@code /api/platform/**} accepts only Platform Operators, whose tokens carry no tenant;</li>
 *   <li>everything else accepts only staff of a tenant: a token without a tenant or branch is
 *       rejected (401) and a Platform Operator is forbidden (403).</li>
 * </ul>
 */
@Configuration
@EnableMethodSecurity
class SecurityConfig {

    static final String PLATFORM_ENDPOINTS = "/api/platform/**";

    @Bean
    @Order(1)
    SecurityFilterChain platformSecurityFilterChain(HttpSecurity http) throws Exception {
        return resourceServer(http.securityMatcher(PLATFORM_ENDPOINTS), StaffJwtConverter.forPlatformEndpoints())
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole(StaffRole.PLATFORM_OPERATOR.name()))
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain tenantSecurityFilterChain(HttpSecurity http) throws Exception {
        return resourceServer(http, StaffJwtConverter.forTenantEndpoints())
                .authorizeHttpRequests(auth -> auth
                        // The container renders an error by dispatching again to /error, which falls under
                        // this chain even when the failed request was a platform one. The original request
                        // was already authorized by its own chain, so let the error page through; otherwise
                        // a Platform Operator's 404 or 400 would turn into a 403.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health/**").permitAll()
                        .anyRequest().access((authentication, context) ->
                                new AuthorizationDecision(authentication.get() instanceof StaffAuthenticationToken)))
                .build();
    }

    private static HttpSecurity resourceServer(HttpSecurity http, StaffJwtConverter converter) throws Exception {
        return http
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.disable()) // bearer tokens only; no cookie-based authentication
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(converter)));
    }

    /** Picked up by Boot's JwtDecoder in addition to the issuer, expiry, and audience checks. */
    @Bean
    OAuth2TokenValidator<Jwt> staffTokenValidator() {
        return new StaffTokenValidator();
    }
}
