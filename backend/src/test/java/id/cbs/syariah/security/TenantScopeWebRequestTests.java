package id.cbs.syariah.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.TestDatabase;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * {@link TenantScope} admits a thread with no authentication. A web request without a token is not
 * one: the security filter chain gives it an anonymous authentication, so it cannot name a tenant.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TenantScopeWebRequestTests.Config.class)
class TenantScopeWebRequestTests {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @TestConfiguration
    static class Config {
        @Bean
        ScopeEnteringFilter scopeEnteringFilter(TenantScope scope) {
            return new ScopeEnteringFilter(scope);
        }
    }

    /** Runs last, so after the security filter chain, and tries to enter a tenant's scope. */
    @Order(Ordered.LOWEST_PRECEDENCE)
    static class ScopeEnteringFilter extends OncePerRequestFilter {

        private final TenantScope scope;
        boolean ran;
        boolean entered;
        RuntimeException thrown;

        ScopeEnteringFilter(TenantScope scope) {
            this.scope = scope;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            ran = true;
            try {
                scope.runInTenant("utsa", () -> entered = true);
            } catch (RuntimeException e) {
                thrown = e;
            }
            chain.doFilter(request, response);
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    ScopeEnteringFilter filter;

    @Test
    void anAnonymousRequestCannotEnterTheScope() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());

        assertThat(filter.ran).isTrue();
        assertThat(filter.entered).isFalse();
        assertThat(filter.thrown).isInstanceOf(AccessDeniedException.class);
    }
}
