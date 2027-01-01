package id.cbs.syariah.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.TestDatabase;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Issue #12, AC5: the real adapter, with Keycloak unreachable (the test properties point it at
 * {@code keycloak.invalid}). The create answers 502 and nothing is written. Test data is synthetic.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(KeycloakUnreachableTests.Tokens.class)
class KeycloakUnreachableTests {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    static final StaffTokens TOKENS = new StaffTokens();
    static final String HQ = TOKENS.bearer("ujia", "ujia.hq", "001", "hq");
    static final String CHECKER = TOKENS.bearer("ujia", "ujia.hq2", "001", "hq");

    @TestConfiguration
    static class Tokens {
        @Bean
        JwtDecoder jwtDecoder(List<OAuth2TokenValidator<Jwt>> staffValidators) {
            var decoder = TOKENS.decoder();
            var validators = new ArrayList<OAuth2TokenValidator<Jwt>>(staffValidators);
            validators.add(JwtValidators.createDefaultWithIssuer(StaffTokens.ISSUER));
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
            return decoder;
        }
    }

    @Autowired
    MockMvc mvc;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        cleanUp();
        owner.execute("insert into branch (tenant_id, code, name) values ('ujia', '001', 'Pusat A')");
        owner.execute("insert into business_date (tenant_id, business_date) values ('ujia', ?)", LocalDate.of(2020, 1, 2));
    }

    @AfterEach
    void cleanUp() {
        for (var table : List.of("approval_request", "staff_member", "branch", "business_date")) {
            owner.execute("delete from " + table + " where tenant_id = 'ujia'");
        }
    }

    /** Keycloak is called only on approval, so asking for the change still works. */
    @Test
    void whenKeycloakCannotBeReachedTheApprovalIs502AndOnlyTheErrorIsRecorded() throws Exception {
        var asked = mvc.perform(post("/api/users").header("Authorization", HQ).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username": "staf.uji01", "fullName": "Staf Uji", "email": "uji01@contoh.test", "branchCode": "001"}"""))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(asked, "$.approvalRequestId")).longValue();
        long auditBefore = ((Number) owner.fetchValue("select max(id) from audit_record")).longValue();

        var body = mvc.perform(post("/api/approvals/{id}/approve", id).header("Authorization", CHECKER))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("keycloak.invalid", "uji01@contoh.test", "staf.uji01");
        assertThat(owner.fetchCount(DSL.table("staff_member"), DSL.field("tenant_id").eq("ujia"))).isZero();
        assertThat(owner.fetchSingle("select status, last_error, decided_by from approval_request where id = ?", id).intoList())
                .containsExactly("PENDING", "KEYCLOAK_UNAVAILABLE", null);
        assertThat(owner.fetch("select action, username, approval_request_id, after::text from audit_record where id > ?", auditBefore).map(r -> r.intoList().toString()))
                .containsExactly("[APPROVAL_REQUEST_APPROVAL_FAILED, ujia.hq2, " + id + ", {\"error\": \"KEYCLOAK_UNAVAILABLE\"}]");
    }
}
