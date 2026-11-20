package id.cbs.syariah.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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
 */
@Configuration
@EnableMethodSecurity
class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**").permitAll()
                        .anyRequest().authenticated())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.disable()) // bearer tokens only; no cookie-based authentication
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(new StaffJwtConverter())))
                .build();
    }

    /** Picked up by Boot's JwtDecoder in addition to the issuer, expiry, and audience checks. */
    @Bean
    OAuth2TokenValidator<Jwt> staffTokenValidator() {
        return new StaffTokenValidator();
    }
}
