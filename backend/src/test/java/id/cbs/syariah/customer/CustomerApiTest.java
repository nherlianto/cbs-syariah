package id.cbs.syariah.customer;

import static id.cbs.syariah.customer.CustomerTestData.body;
import static id.cbs.syariah.customer.CustomerTestData.person;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.staff.StaffTokens;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/** Two tenants with branches 001 and 002, their staff, and the customer API. Test data is invented. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(CustomerApiTest.Tokens.class)
abstract class CustomerApiTest {

    static final StaffTokens TOKENS = new StaffTokens();
    static final String TELLER = TOKENS.bearer("ujia", "ujia.teller1", "002", "teller");
    static final String BACKOFFICE = TOKENS.bearer("ujia", "ujia.bo1", "002", "backoffice");
    static final String SUPERVISOR = TOKENS.bearer("ujia", "ujia.spv1", "002", "supervisor");
    static final String HQ = TOKENS.bearer("ujia", "ujia.hq1", "001", "hq");
    /** Staff of the tenant's other branch. */
    static final String TELLER_001 = TOKENS.bearer("ujia", "ujia.teller9", "001", "teller");
    static final String SUPERVISOR_001 = TOKENS.bearer("ujia", "ujia.spv9", "001", "supervisor");
    /** Staff of the other tenant, in a branch with the same code. */
    static final String TELLER_B = TOKENS.bearer("ujib", "ujib.teller1", "002", "teller");
    static final String SUPERVISOR_B = TOKENS.bearer("ujib", "ujib.spv1", "002", "supervisor");
    static final String HQ_B = TOKENS.bearer("ujib", "ujib.hq1", "002", "hq");

    static final String FIRST = "0000000001";
    static final String SECOND = "0000000002";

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

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        cleanUp();
        for (var tenant : List.of("ujia", "ujib")) {
            owner.execute("insert into branch (tenant_id, code, name) values (?, '001', 'Pusat'), (?, '002', 'Cabang')", tenant, tenant);
            owner.execute("insert into business_date (tenant_id, business_date) values (?, ?)", tenant, LocalDate.of(2020, 1, 2));
        }
    }

    @AfterEach
    void cleanUp() {
        owner.execute("truncate audit_record");
        for (var table : List.of("customer_entity_licence", "customer_entity_owner", "customer_entity_person", "customer_entity",
                "customer_risk_level", "customer", "customer_counter", "approval_request", "branch", "business_date")) {
            owner.execute("delete from " + table + " where tenant_id in ('ujia', 'ujib')");
        }
    }

    ResultActions register(String token, String body) throws Exception {
        return mvc.perform(post("/api/customers").header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions change(String token, String cifNumber, String body) throws Exception {
        return mvc.perform(put("/api/customers/{cif}", cifNumber).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions view(String token, String cifNumber) throws Exception {
        return mvc.perform(get("/api/customers/{cif}", cifNumber).header("Authorization", token));
    }

    ResultActions search(String token, Map<String, Object> criteria, String... params) throws Exception {
        var request = post("/api/customers/search").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(CustomerTestData.JSON.writeValueAsString(criteria));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request);
    }

    ResultActions act(String token, long request, String action) throws Exception {
        return mvc.perform(post("/api/approvals/{id}/" + action, request).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"Data salah\"}"));
    }

    ResultActions requests(String token) throws Exception {
        return mvc.perform(get("/api/approvals").header("Authorization", token));
    }

    static long id(ResultActions asked) throws Exception {
        var answer = asked.andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(answer, "$.approvalRequestId")).longValue();
    }

    /** Registers a customer in branch 002 of tenant A, approved; returns the request's id. */
    long registered(Map<String, Object> person) throws Exception {
        long id = id(register(TELLER, body(person)));
        act(HQ, id, "approve").andExpect(status().isOk());
        return id;
    }

    long registered(int sequence) throws Exception {
        return registered(person(sequence));
    }

    int customers(String tenant) {
        return ((Number) owner.fetchValue("select count(*) from customer where tenant_id = ?", tenant)).intValue();
    }

    Object column(String name, String cifNumber) {
        return owner.fetchValue("select " + name + " from customer where tenant_id = 'ujia' and cif_number = ?", cifNumber);
    }

    /**
     * The answers to approving both, where neither may pass the tenant's counter row until both have
     * reached it. Without the lock there, both would already have checked for duplicates by then.
     */
    List<Integer> approvedAtOnce(long first, long second) throws Exception {
        owner.execute("insert into customer_counter (tenant_id, last_number) values ('ujia', 0) on conflict do nothing");
        var executor = Executors.newFixedThreadPool(2);
        try {
            var answers = owner.transactionResult(t -> {
                t.dsl().execute("select * from customer_counter where tenant_id = 'ujia' for update");
                var approvals = List.of(first, second).stream().map(id -> executor.submit(
                        () -> act(SUPERVISOR, id, "approve").andReturn().getResponse().getStatus())).toList();
                awaitLockWaits(2);
                return approvals;
            });
            return List.of(answers.get(0).get(30, TimeUnit.SECONDS), answers.get(1).get(30, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    void awaitLockWaits(int waiting) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            if ((Long) owner.fetchValue("select count(*) from pg_stat_activity where wait_event_type = 'Lock'") == waiting) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("not " + waiting + " waiting for a lock");
    }

    String requestStatus(long id) {
        return (String) owner.fetchValue("select status from approval_request where id = ?", id);
    }

    long requestCount() {
        return (Long) owner.fetchValue("select count(*) from approval_request");
    }
}
