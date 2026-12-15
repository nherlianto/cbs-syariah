package id.cbs.syariah.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withCreatedEntity;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.staff.StaffAccounts.StaffAccount;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * The adapter's own rule (issue #12, AC4): right before every Admin API call on a user, it reads
 * the user and checks its {@code tenant} attribute. The mock server fails on any request out of
 * the expected order, so a missing check, or a call sent after a failed one, fails the test.
 */
class KeycloakStaffAccountsTests {

    static final String BASE = "http://keycloak.test/admin/realms/cbs";
    static final String ID = "u-1";
    static final StaffAccount ACCOUNT = new StaffAccount("ujia.staf.uji01", "Staf Uji", "uji01@contoh.test", "002", Set.of());

    MockRestServiceServer server;
    KeycloakStaffAccounts accounts;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        accounts = new KeycloakStaffAccounts(builder.build(), "cbs");
    }

    static String user(String tenant) {
        return """
                {"id": "%s", "username": "ujia.staf.uji01", "email": "uji01@contoh.test", "enabled": true,
                 "attributes": {"tenant": ["%s"], "branch": ["001"]}}""".formatted(ID, tenant);
    }

    void expectFind(String tenant) {
        server.expect(requestTo(BASE + "/users?username=ujia.staf.uji01&exact=true&briefRepresentation=false"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[" + user(tenant) + "]", MediaType.APPLICATION_JSON));
    }

    void expectTenantCheck(String tenant) {
        server.expect(requestTo(BASE + "/users/" + ID)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(user(tenant), MediaType.APPLICATION_JSON));
    }

    @Test
    void anUpdateChecksTheTenantRightBeforeEachCallOnTheUser() {
        expectFind("ujia");
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID)).andExpect(method(HttpMethod.PUT)).andRespond(withNoContent());
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/logout")).andExpect(method(HttpMethod.POST))
                .andRespond(withNoContent());

        accounts.update("ujia", ACCOUNT, true);

        server.verify();
    }

    @Test
    void whenTheUserTurnsOutToBeAnotherTenantsNothingIsChanged() {
        expectFind("ujia");
        expectTenantCheck("ujib");

        assertThatThrownBy(() -> accounts.update("ujia", ACCOUNT, true)).isInstanceOf(StaffAccountNotFoundException.class);

        server.verify();
    }

    @Test
    void whenTheTenantChangesBeforeEndingSessionsTheyAreNotEndedAndTheChangeIsNotUndoneOnTheOtherTenant() {
        expectFind("ujia");
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID)).andExpect(method(HttpMethod.PUT)).andRespond(withNoContent());
        expectTenantCheck("ujib");
        // The undo checks the tenant again, finds the other tenant's, and leaves the user alone.
        expectTenantCheck("ujib");

        assertThatThrownBy(() -> accounts.update("ujia", ACCOUNT, true)).isInstanceOf(StaffAccountNotFoundException.class);

        server.verify();
    }

    @Test
    void aCreateChecksTheTenantRightBeforeEachCallOnTheNewUser() {
        server.expect(requestTo(BASE + "/users?username=ujia.staf.uji01&exact=true&briefRepresentation=false"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/users")).andExpect(method(HttpMethod.POST))
                .andRespond(withCreatedEntity(URI.create(BASE + "/users/" + ID)));
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/role-mappings/realm")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/role-mappings/realm/available"))
                .andRespond(withSuccess("[{\"id\": \"r-hq\", \"name\": \"hq\"}]", MediaType.APPLICATION_JSON));
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/role-mappings/realm")).andExpect(method(HttpMethod.POST))
                .andRespond(withNoContent());
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/execute-actions-email?lifespan=259200"))
                .andExpect(method(HttpMethod.PUT)).andRespond(withNoContent());

        accounts.create("ujia", List.of(new StaffAccount("ujia.staf.uji01", "Staf Uji", "uji01@contoh.test", "001",
                Set.of(StaffRole.HQ))));

        server.verify();
    }

    @Test
    void onlyASingleTenantAttributeOfExactlyTheTenantCounts() {
        assertThat(KeycloakStaffAccounts.ownedBy(Map.of("attributes", Map.of("tenant", List.of("ujia"))), "ujia")).isTrue();

        assertThat(KeycloakStaffAccounts.ownedBy(Map.of(), "ujia")).isFalse();
        assertThat(KeycloakStaffAccounts.ownedBy(Map.of("attributes", Map.of()), "ujia")).isFalse();
        assertThat(KeycloakStaffAccounts.ownedBy(Map.of("attributes", Map.of("tenant", List.of())), "ujia")).isFalse();
        assertThat(KeycloakStaffAccounts.ownedBy(Map.of("attributes", Map.of("tenant", List.of("ujia", "ujib"))), "ujia"))
                .isFalse();
        assertThat(KeycloakStaffAccounts.ownedBy(Map.of("attributes", Map.of("tenant", List.of("UJIA"))), "ujia")).isFalse();
        assertThat(KeycloakStaffAccounts.ownedBy(Map.of("attributes", Map.of("tenant", "ujia")), "ujia")).isFalse();
    }
}
