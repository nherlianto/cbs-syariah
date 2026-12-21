package id.cbs.syariah.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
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
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/users")).andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.username").value("ujia.staf.uji01"))
                .andExpect(jsonPath("$.attributes.tenant").value(org.hamcrest.Matchers.contains("ujia")))
                .andExpect(jsonPath("$.credentials").doesNotExist())
                .andRespond(withCreatedEntity(URI.create(BASE + "/users/" + ID)));
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/role-mappings/realm")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/role-mappings/realm/available"))
                .andRespond(withSuccess("[{\"id\": \"r-hq\", \"name\": \"hq\"}]", MediaType.APPLICATION_JSON));
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/role-mappings/realm")).andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$[0].name").value("hq"))
                .andRespond(withNoContent());
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/execute-actions-email?lifespan=259200"))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(content().json("[\"UPDATE_PASSWORD\"]"))
                .andRespond(withNoContent());

        accounts.create("ujia", List.of(new StaffAccount("ujia.staf.uji01", "Staf Uji", "uji01@contoh.test", "001",
                Set.of(StaffRole.HQ))));

        server.verify();
    }

    void expectGet(String path, String json) {
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + path)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    /** The checks a leftover user goes through before it is taken over, each after a tenant check. */
    void expectLeftoverChecks(String roleMappings) {
        expectFind("ujia");
        expectTenantCheck("ujia");
        expectGet("/credentials", "[]");
        expectGet("/federated-identity", "[]");
        expectGet("/groups", "[]");
        expectGet("/role-mappings", roleMappings);
    }

    static final StaffAccount NEW_ACCOUNT = new StaffAccount("ujia.staf.uji01", "Staf Uji", "uji01@contoh.test", "001", Set.of());

    /**
     * Review of #24: the leftover is deleted and a new user created, so a set-password link sent for the
     * leftover, which names its id, stops working; taking the leftover over in place kept that link alive.
     */
    @Test
    void aTakeoverReplacesTheLeftoverWithANewUserCheckingTheTenantBeforeEachCall() {
        expectLeftoverChecks("{\"realmMappings\": [{\"name\": \"default-roles-cbs\"}]}");
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID)).andExpect(method(HttpMethod.DELETE)).andRespond(withNoContent());
        server.expect(requestTo(BASE + "/users")).andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.username").value("ujia.staf.uji01"))
                .andRespond(withCreatedEntity(URI.create(BASE + "/users/u-2")));
        server.expect(requestTo(BASE + "/users/u-2")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(user("ujia").replace("\"" + ID + "\"", "\"u-2\""), MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/users/u-2/execute-actions-email?lifespan=259200"))
                .andExpect(method(HttpMethod.PUT)).andRespond(withNoContent());

        accounts.create("ujia", List.of(NEW_ACCOUNT));

        server.verify();
    }

    @Test
    void whenTheTenantChangesBeforeTheTakeoverNothingIsWritten() {
        expectLeftoverChecks("{}");
        expectTenantCheck("ujib");

        assertThatThrownBy(() -> accounts.create("ujia", List.of(NEW_ACCOUNT)))
                .isInstanceOf(StaffAccountNotFoundException.class);

        server.verify();
    }

    @Test
    void aLeftoverWithClientRolesIsNotTakenOver() {
        expectLeftoverChecks("{\"clientMappings\": {\"lain\": {\"mappings\": [{\"name\": \"x\"}]}}}");

        assertThatThrownBy(() -> accounts.create("ujia", List.of(NEW_ACCOUNT)))
                .isInstanceOf(DuplicateStaffMemberException.class);

        server.verify();
    }

    @Test
    void aLeftoverWithARealmRoleNotAskedForIsNotTakenOver() {
        expectLeftoverChecks("{\"realmMappings\": [{\"name\": \"default-roles-cbs\"}, {\"name\": \"supervisor\"}]}");

        assertThatThrownBy(() -> accounts.create("ujia", List.of(NEW_ACCOUNT)))
                .isInstanceOf(DuplicateStaffMemberException.class);

        server.verify();
    }

    @Test
    void lookingForHqStaffChecksTheTenantBeforeReadingRoles() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE + "/users?q=tenant:ujia&")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[" + user("ujia") + "]", MediaType.APPLICATION_JSON));
        expectGet("/role-mappings/realm/composite", "[{\"name\": \"hq\"}]");

        assertThat(accounts.tenantHasHqStaff("ujia", Set.of())).isTrue();

        server.verify();
    }

    @Test
    void whenTheEmailFailsTheRoleAndTheUserAreRemovedEachAfterATenantCheck() {
        server.expect(requestTo(BASE + "/users?username=ujia.staf.uji01&exact=true&briefRepresentation=false"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/users")).andExpect(method(HttpMethod.POST))
                .andRespond(withCreatedEntity(URI.create(BASE + "/users/" + ID)));
        expectGet("/role-mappings/realm", "[]");
        expectGet("/role-mappings/realm/available", "[{\"id\": \"r-hq\", \"name\": \"hq\"}]");
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/role-mappings/realm")).andExpect(method(HttpMethod.POST))
                .andRespond(withNoContent());
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/execute-actions-email?lifespan=259200"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withServerError());
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID + "/role-mappings/realm")).andExpect(method(HttpMethod.DELETE))
                .andRespond(withNoContent());
        expectTenantCheck("ujia");
        server.expect(requestTo(BASE + "/users/" + ID)).andExpect(method(HttpMethod.DELETE)).andRespond(withNoContent());

        assertThatThrownBy(() -> accounts.create("ujia", List.of(new StaffAccount("ujia.staf.uji01", "Staf Uji",
                "uji01@contoh.test", "001", Set.of(StaffRole.HQ))))).isInstanceOf(StaffAccountsUnavailableException.class);

        server.verify();
    }

    /** Review of #24: a value Keycloak's user profile refuses is the caller's mistake, not an outage (502). */
    @Test
    void aValueKeycloakRefusesIsAFieldErrorNotAnOutage() {
        server.expect(requestTo(BASE + "/users?username=ujia.staf.uji01&exact=true&briefRepresentation=false"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/users")).andExpect(method(HttpMethod.POST))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest()
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"field\": \"firstName\", \"errorMessage\": \"error-person-name-invalid-character\"}"));

        assertThatThrownBy(() -> accounts.create("ujia", List.of(NEW_ACCOUNT)))
                .isInstanceOf(InvalidStaffMemberException.class)
                .hasMessageContaining("fullName");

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
