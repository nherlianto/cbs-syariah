package id.cbs.syariah.staff;

import static id.cbs.syariah.TestKeycloak.attribute;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.TestKeycloak;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.TestStaff;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.yaml.snakeyaml.Yaml;

/**
 * Issue #12 end to end: the staff directory writes through to a real Keycloak (Testcontainers)
 * with the dev realm imported, and Keycloak's emails go to a real Mailpit. Tenant A ({@code ujia})
 * has branches 001 and 002, tenant B ({@code ujib}) branch 001, tenant C ({@code ujic}) is being
 * onboarded and has branch 001 and no staff. Test data is synthetic.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(KeycloakWriteThroughTests.Tokens.class)
class KeycloakWriteThroughTests {

    @DynamicPropertySource
    static void containers(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
        TestKeycloak.SHARED.register(registry);
    }

    static final StaffTokens TOKENS = new StaffTokens();
    static final String HQ = TOKENS.bearer("ujia", "ujia.hq", "002", "hq");
    /** Approves what HQ asks for. */
    static final String CHECKER = TOKENS.bearer("ujia", "ujia.hq2", "001", "hq");
    static final String HQ_B = TOKENS.bearer("ujib", "ujib.hq", "001", "hq");
    static final String OPERATOR = TOKENS.platformOperatorBearer("platform.op1");
    static final List<String> TENANTS = List.of("ujia", "ujib", "ujic");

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

    @Autowired
    StaffDirectory directory;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();
    final TestKeycloak keycloak = TestKeycloak.SHARED;

    long auditBaseline;

    @BeforeEach
    void setUp() {
        cleanUp();
        auditBaseline = ((Number) owner.fetchValue("select coalesce(max(id), 0) from audit_record")).longValue();
        owner.execute("insert into branch (tenant_id, code, name) values ('ujia', '001', 'Pusat A'),"
                + " ('ujia', '002', 'Cabang A'), ('ujib', '001', 'Pusat B'), ('ujic', '001', 'Pusat C')");
        owner.execute("insert into business_date (tenant_id, business_date) values ('ujia', ?), ('ujib', ?), ('ujic', ?)",
                LocalDate.of(2020, 1, 2), LocalDate.of(2021, 6, 30), LocalDate.of(2022, 3, 4));
    }

    @AfterEach
    void cleanUp() {
        for (var table : List.of("approval_request", "staff_member", "branch", "business_date")) {
            owner.execute("delete from " + table + " where tenant_id in ('ujia', 'ujib', 'ujic')");
        }
        keycloak.deleteUsersOf(TENANTS.toArray(String[]::new));
        keycloak.deleteMessages();
    }

    static String body(String username, String email, String branchCode) {
        return """
                {"username": "%s", "fullName": "Staf Uji", "email": "%s", "branchCode": "%s"}"""
                .formatted(username, email, branchCode);
    }

    ResultActions postAs(String token, String json) throws Exception {
        return mvc.perform(post("/api/users").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    ResultActions putAs(String token, long id, String json) throws Exception {
        return mvc.perform(put("/api/users/{id}", id).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    ResultActions onboard(String token, String tenant, String json) throws Exception {
        return mvc.perform(post("/api/platform/tenants/{code}/hq-staff", tenant).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    /** The answer to a second HQ Staff Member approving the change just asked for, which is when it reaches Keycloak. */
    ResultActions approve(ResultActions asked) throws Exception {
        var answer = asked.andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(answer, "$.approvalRequestId")).longValue();
        return mvc.perform(post("/api/approvals/{id}/approve", id).header("Authorization", CHECKER));
    }

    long create(String username, String email) throws Exception {
        approve(postAs(HQ, body(username, email, "001"))).andExpect(status().isOk());
        return ((Number) owner.fetchValue("select id from staff_member where tenant_id = 'ujia' and email = ?", email)).longValue();
    }

    int staffCount(String tenant) {
        return owner.fetchCount(DSL.table("staff_member"), DSL.field("tenant_id").eq(tenant));
    }

    // AC1: the cbs-api-admin client

    @Test
    void theAdminClientIsConfidentialWithAServiceAccountLimitedToUserManagement() {
        List<Map<String, Object>> clients = keycloak.admin().get()
                .uri(u -> u.path("/clients").queryParam("clientId", TestKeycloak.ADMIN_CLIENT_ID).build())
                .retrieve().body(List.class);
        assertThat(clients).singleElement().satisfies(client -> {
            assertThat(client).containsEntry("publicClient", false)
                    .containsEntry("serviceAccountsEnabled", true)
                    .containsEntry("standardFlowEnabled", false)
                    .containsEntry("directAccessGrantsEnabled", false)
                    .containsEntry("implicitFlowEnabled", false);
        });
        var clientId = (String) clients.get(0).get("id");

        Map<String, Object> serviceAccount = keycloak.admin().get()
                .uri("/clients/{id}/service-account-user", clientId).retrieve().body(Map.class);
        Map<String, Object> mappings = keycloak.admin().get()
                .uri("/users/{id}/role-mappings", serviceAccount.get("id")).retrieve().body(Map.class);
        List<String> realmManagement = JsonPath.read(mappings, "$.clientMappings.realm-management.mappings[*].name");
        assertThat(realmManagement).containsExactlyInAnyOrder("manage-users", "view-users", "query-users");
        List<String> otherClients = JsonPath.read(mappings, "$.clientMappings.*.client");
        assertThat(otherClients).containsExactly("realm-management");
        assertThat(mappings.get("realmMappings")).as("no realm roles").satisfiesAnyOf(
                m -> assertThat(m).isNull(), m -> assertThat((List<?>) m).isEmpty());
    }

    @Test
    void theAdminClientSecretComesFromAnEnvironmentVariable() throws Exception {
        String realmFile = Files.readString(Path.of("../infra/keycloak/cbs-realm.json"));
        List<String> secrets = JsonPath.read(realmFile, "$.clients[?(@.clientId == 'cbs-api-admin')].secret");
        assertThat(secrets).containsExactly("${CBS_API_ADMIN_SECRET}");

        List<Map<String, Object>> clients = keycloak.admin().get()
                .uri(u -> u.path("/clients").queryParam("clientId", TestKeycloak.ADMIN_CLIENT_ID).build())
                .retrieve().body(List.class);
        Map<String, Object> secret = keycloak.admin().get()
                .uri("/clients/{id}/client-secret", clients.get(0).get("id")).retrieve().body(Map.class);
        assertThat(secret).containsEntry("value", keycloak.adminSecret());

        Map<String, Object> environment = (Map<String, Object>) service(composeFile(), "keycloak").get("environment");
        assertThat((String) environment.get("CBS_API_ADMIN_SECRET")).matches("\\$\\{CBS_API_ADMIN_SECRET(:-[^}]*)?\\}");

        Map<String, Object> application = new Yaml().load(Files.readString(Path.of("src/main/resources/application.yml")));
        assertThat((String) JsonPath.read(application, "$.cbs.keycloak.admin.client-secret"))
                .as("no default outside the dev profile").isEqualTo("${CBS_KEYCLOAK_ADMIN_SECRET}");
    }

    // AC2: creating a Staff Member creates the Keycloak user

    @Test
    void creatingAStaffMemberCreatesTheKeycloakUserWithTheTenantPrefixAttributesAndNoPassword() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");

        var user = keycloak.user("ujia.staf.uji01");
        assertThat(user).as("Keycloak user").isNotNull();
        assertThat(user).containsEntry("email", "uji01@contoh.test").containsEntry("enabled", true);
        assertThat(attribute(user, "tenant")).isEqualTo("ujia");
        assertThat(attribute(user, "branch")).isEqualTo("001");
        assertThat(keycloak.credentials((String) user.get("id"))).as("no password").isEmpty();
        assertThat(keycloak.realmRoles((String) user.get("id"))).doesNotContain("hq");
        assertThat(owner.fetchValue("select username from staff_member where id = ?", id)).isEqualTo("ujia.staf.uji01");
    }

    @Test
    void aUsernameThatAlreadyCarriesTheTenantPrefixKeepsIt() throws Exception {
        create("ujia.staf.uji01", "uji01@contoh.test");

        assertThat(keycloak.user("ujia.staf.uji01")).isNotNull();
        assertThat(keycloak.user("ujia.ujia.staf.uji01")).isNull();
    }

    @Test
    void theNewStaffMemberGetsAKeycloakEmailAskingThemToSetAPassword() throws Exception {
        create("staf.uji01", "uji01@contoh.test");

        assertThat(keycloak.messages()).singleElement().satisfies(message -> {
            List<String> to = JsonPath.read(message, "$.To[*].Address");
            assertThat(to).containsExactly("uji01@contoh.test");
            assertThat(message).containsEntry("Subject", "Perbarui akun CBS Syariah Anda");
            assertThat(keycloak.messageHtml((String) message.get("ID")))
                    .contains("Kantor pusat meminta Anda", "Ganti kata sandi", "/realms/cbs/login-actions/action-token");
            assertThat(keycloak.messageText((String) message.get("ID")))
                    .contains("Kantor pusat meminta Anda", "Ganti kata sandi")
                    .contains("/realms/cbs/login-actions/action-token");
        });
    }

    // AC3: changing the branch

    @Test
    void changingTheBranchSetsTheKeycloakAttributeAndEndsTheirSessions() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");
        var userId = (String) keycloak.user("ujia.staf.uji01").get("id");
        var refreshToken = keycloak.logIn(userId, "ujia.staf.uji01");
        assertThat(keycloak.sessionCount(userId)).isOne();

        approve(putAs(HQ, id, """
                {"fullName": "Staf Uji", "email": "uji01@contoh.test", "branchCode": "002"}"""))
                .andExpect(status().isOk());

        assertThat(attribute(keycloak.user("ujia.staf.uji01"), "branch")).isEqualTo("002");
        assertThat(keycloak.sessionCount(userId)).isZero();
        assertThat(keycloak.canRefresh(refreshToken)).isFalse();
    }

    @Test
    void changesThatKeepTheBranchUpdateNameAndEmailAndKeepTheirSessions() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");
        var userId = (String) keycloak.user("ujia.staf.uji01").get("id");
        keycloak.logIn(userId, "ujia.staf.uji01");

        approve(putAs(HQ, id, """
                {"fullName": "Nama Baru", "email": "baru@contoh.test", "branchCode": "001"}"""))
                .andExpect(status().isOk());

        var user = keycloak.user("ujia.staf.uji01");
        assertThat(user).containsEntry("email", "baru@contoh.test").containsEntry("firstName", "Nama Baru");
        assertThat(attribute(user, "branch")).isEqualTo("001");
        assertThat(keycloak.sessionCount(userId)).isOne();
    }

    // AC4: the tenant check before every Admin API call; tenant and username never change

    @Test
    void aKeycloakUserOfAnotherTenantIsRefusedAndNothingChanges() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");
        var userId = (String) keycloak.user("ujia.staf.uji01").get("id");
        keycloak.setAttribute(userId, "tenant", "ujib");
        var refreshToken = keycloak.logIn(userId, "ujia.staf.uji01");

        approve(putAs(HQ, id, """
                {"fullName": "Nama Baru", "email": "baru@contoh.test", "branchCode": "002"}"""))
                .andExpect(status().isConflict());

        var user = keycloak.user("ujia.staf.uji01");
        assertThat(attribute(user, "branch")).isEqualTo("001");
        assertThat(user).containsEntry("email", "uji01@contoh.test");
        assertThat(keycloak.canRefresh(refreshToken)).as("sessions untouched").isTrue();
        assertThat(owner.fetchValue("select branch_code from staff_member where id = ?", id)).isEqualTo("001");
        assertThat(auditRecords("ujia", "STAFF_MEMBER_UPDATED")).isZero();
    }

    @Test
    void creatingAMemberWhoseKeycloakUserBelongsToAnotherTenantChangesNothing() throws Exception {
        var userId = keycloak.createUser("ujia.staf.uji01", "milik.b@contoh.test", "ujib", "001");

        approve(postAs(HQ, body("staf.uji01", "uji01@contoh.test", "002"))).andExpect(status().isConflict());

        assertThat(staffCount("ujia")).isZero();
        var user = keycloak.user("ujia.staf.uji01");
        assertThat(user.get("id")).isEqualTo(userId);
        assertThat(attribute(user, "tenant")).isEqualTo("ujib");
        assertThat(user).containsEntry("email", "milik.b@contoh.test");
        assertThat(keycloak.messages()).isEmpty();
    }

    @Test
    void anotherTenantsHqCannotReachTheKeycloakUser() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");

        putAs(HQ_B, id, """
                {"fullName": "Diambil", "email": "diambil@contoh.test", "branchCode": "001"}""")
                .andExpect(status().isNotFound());

        var user = keycloak.user("ujia.staf.uji01");
        assertThat(user).containsEntry("email", "uji01@contoh.test");
        assertThat(attribute(user, "tenant")).isEqualTo("ujia");
        assertThat(attribute(user, "branch")).isEqualTo("001");
        var row = owner.fetchSingle("select email, branch_code from staff_member where id = ?", id);
        assertThat(row.intoList()).containsExactly("uji01@contoh.test", "001");
        assertThat(auditRecords("ujib", "STAFF_MEMBER_UPDATED")).isZero();
    }

    @Test
    void updatesNeverChangeTheKeycloakTenantOrUsername() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");
        var userId = keycloak.user("ujia.staf.uji01").get("id");

        putAs(HQ, id, """
                {"username": "ujia.lain", "fullName": "Nama Baru", "email": "uji01@contoh.test", "branchCode": "002"}""")
                .andExpect(status().isBadRequest());
        approve(putAs(HQ, id, """
                {"fullName": "Nama Baru", "email": "uji01@contoh.test", "branchCode": "002",
                 "tenant": "ujib", "tenantId": "ujib", "attributes": {"tenant": ["ujib"]}}"""))
                .andExpect(status().isOk());

        var user = keycloak.user("ujia.staf.uji01");
        assertThat(user.get("id")).isEqualTo(userId);
        assertThat(attribute(user, "tenant")).isEqualTo("ujia");
        assertThat(keycloak.user("ujia.lain")).isNull();
    }

    // AC5: idempotent calls; Keycloak failure rolls back and answers 502

    @Test
    void creatingOverAnOrphanedKeycloakUserOfTheSameTenantSetsItsState() throws Exception {
        // Left behind when Keycloak succeeded but the database transaction then failed.
        var userId = keycloak.createUser("ujia.staf.uji01", "lama@contoh.test", "ujia", "002");

        create("staf.uji01", "uji01@contoh.test");
        postAs(HQ, body("staf.uji01", "uji01@contoh.test", "002")).andExpect(status().isConflict());

        var user = keycloak.user("ujia.staf.uji01");
        // A new user, not the leftover: a set-password link already sent for the leftover names its id.
        assertThat(user.get("id")).isNotEqualTo(userId);
        assertThat(user).containsEntry("email", "uji01@contoh.test").containsEntry("firstName", "Staf Uji");
        assertThat(attribute(user, "branch")).isEqualTo("001");
        assertThat(keycloak.credentials((String) user.get("id"))).isEmpty();
        assertThat(staffCount("ujia")).isOne();
        assertThat(keycloak.messages()).singleElement().satisfies(message ->
                assertThat((List<String>) JsonPath.read(message, "$.To[*].Address")).containsExactly("uji01@contoh.test"));
    }

    @Test
    void aLeftoverKeycloakUserWithAPasswordIsNotTakenOver() throws Exception {
        var userId = keycloak.createUser("ujia.staf.uji01", "lama@contoh.test", "ujia", "001");
        var refreshToken = keycloak.logIn(userId, "ujia.staf.uji01");

        approve(postAs(HQ, body("staf.uji01", "uji01@contoh.test", "002"))).andExpect(status().isConflict());

        assertThat(staffCount("ujia")).isZero();
        var user = keycloak.user("ujia.staf.uji01");
        assertThat(user).containsEntry("email", "lama@contoh.test");
        assertThat(attribute(user, "branch")).isEqualTo("001");
        assertThat(keycloak.canRefresh(refreshToken)).isTrue();
        assertThat(keycloak.messages()).isEmpty();
    }

    @Test
    void aLeftoverKeycloakUserWithRolesNotAskedForIsNotTakenOver() throws Exception {
        var userId = keycloak.createUser("ujia.staf.uji01", "lama@contoh.test", "ujia", "001");
        grantHq(userId);

        approve(postAs(HQ, body("staf.uji01", "uji01@contoh.test", "002"))).andExpect(status().isConflict());

        assertThat(staffCount("ujia")).isZero();
        assertThat(keycloak.user("ujia.staf.uji01")).containsEntry("email", "lama@contoh.test");
        assertThat(keycloak.messages()).isEmpty();
    }

    @Test
    void aLeftoverKeycloakUserInAGroupIsNotTakenOver() throws Exception {
        var userId = keycloak.createUser("ujia.staf.uji01", "lama@contoh.test", "ujia", "001");
        var groupId = keycloak.createGroupWithRealmRole("uji-hq-ujia", "hq");
        try {
            keycloak.admin().put().uri("/users/{id}/groups/{group}", userId, groupId).retrieve().toBodilessEntity();

            approve(postAs(HQ, body("staf.uji01", "uji01@contoh.test", "002"))).andExpect(status().isConflict());

            assertThat(staffCount("ujia")).isZero();
            assertThat(keycloak.user("ujia.staf.uji01")).containsEntry("email", "lama@contoh.test");
            assertThat(keycloak.messages()).isEmpty();
        } finally {
            keycloak.admin().delete().uri("/groups/{id}", groupId).retrieve().toBodilessEntity();
        }
    }

    @Test
    void aDisabledLeftoverKeycloakUserIsNotTakenOver() throws Exception {
        var userId = keycloak.createUser("ujia.staf.uji01", "lama@contoh.test", "ujia", "001");
        keycloak.setEnabled(userId, false);

        approve(postAs(HQ, body("staf.uji01", "uji01@contoh.test", "002"))).andExpect(status().isConflict());

        assertThat(staffCount("ujia")).isZero();
        assertThat(keycloak.user("ujia.staf.uji01")).containsEntry("enabled", false).containsEntry("email", "lama@contoh.test");
    }

    @Test
    void editingAStaffMemberLeavesADisabledKeycloakUserDisabled() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");
        var userId = (String) keycloak.user("ujia.staf.uji01").get("id");
        keycloak.setEnabled(userId, false);

        approve(putAs(HQ, id, """
                {"fullName": "Nama Baru", "email": "uji01@contoh.test", "branchCode": "002"}"""))
                .andExpect(status().isOk());

        var user = keycloak.user("ujia.staf.uji01");
        assertThat(user).containsEntry("enabled", false).containsEntry("firstName", "Nama Baru");
        assertThat(attribute(user, "branch")).isEqualTo("002");
    }

    @Test
    void repeatingAnUpdateLeavesTheSameStateAndDoesNotEndSessionsAgain() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");
        var userId = (String) keycloak.user("ujia.staf.uji01").get("id");
        var change = """
                {"fullName": "Nama Baru", "email": "baru@contoh.test", "branchCode": "002"}""";

        approve(putAs(HQ, id, change)).andExpect(status().isOk());
        var refreshToken = keycloak.logIn(userId, "ujia.staf.uji01");
        approve(putAs(HQ, id, change)).andExpect(status().isOk());

        var user = keycloak.user("ujia.staf.uji01");
        assertThat(attribute(user, "branch")).isEqualTo("002");
        assertThat(user).containsEntry("email", "baru@contoh.test").containsEntry("firstName", "Nama Baru");
        assertThat(keycloak.sessionCount(userId)).isOne();
        assertThat(keycloak.canRefresh(refreshToken)).isTrue();
    }

    @Test
    void whenTheDatabaseRollsBackAfterKeycloakSucceededTheKeycloakChangeIsUndone() {
        var staff = TestStaff.staff("ujia", "ujia.hq", "002", StaffRole.HQ);
        assertThatThrownBy(() -> TestStaff.runAs(staff, () -> tx.executeWithoutResult(s -> {
            directory.create(new NewStaffMember("staf.uji01", "Staf Uji", "uji01@contoh.test", "001"), staff, 7);
            assertThat(keycloak.user("ujia.staf.uji01")).as("created inside the transaction").isNotNull();
            throw new IllegalStateException("gagal setelah Keycloak");
        }))).isInstanceOf(IllegalStateException.class).hasMessage("gagal setelah Keycloak");

        assertThat(keycloak.user("ujia.staf.uji01")).isNull();
        assertThat(staffCount("ujia")).isZero();
    }

    @Test
    void whenTheDatabaseRollsBackAfterAKeycloakUpdateTheUserIsRestored() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");
        var staff = TestStaff.staff("ujia", "ujia.hq", "002", StaffRole.HQ);

        assertThatThrownBy(() -> TestStaff.runAs(staff, () -> tx.executeWithoutResult(s -> {
            var changes = new StaffMemberChanges(null, "Nama Baru", "baru@contoh.test", "002");
            directory.update(directory.checkUpdate(id, changes, staff), changes, staff, 7);
            var changed = keycloak.user("ujia.staf.uji01");
            assertThat(attribute(changed, "branch")).as("changed inside the transaction").isEqualTo("002");
            assertThat(changed).containsEntry("email", "baru@contoh.test");
            throw new IllegalStateException("gagal setelah Keycloak");
        }))).isInstanceOf(IllegalStateException.class).hasMessage("gagal setelah Keycloak");

        var user = keycloak.user("ujia.staf.uji01");
        assertThat(attribute(user, "branch")).isEqualTo("001");
        assertThat(user).containsEntry("email", "uji01@contoh.test").containsEntry("firstName", "Staf Uji");
        assertThat(owner.fetchValue("select branch_code from staff_member where id = ?", id)).isEqualTo("001");
    }

    @Test
    void whenKeycloakCannotSendTheEmailTheApprovalIs502AndNothingIsLeftBehind() throws Exception {
        breakSmtp(() -> approve(postAs(HQ, body("staf.uji01", "uji01@contoh.test", "001")))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502)));

        assertThat(staffCount("ujia")).isZero();
        assertThat(keycloak.user("ujia.staf.uji01")).as("Keycloak user removed again").isNull();
        assertThat(auditRecords("ujia", "STAFF_MEMBER_CREATED")).isZero();
    }

    @Test
    void whenKeycloakRefusesTheUpdateNothingChanges() throws Exception {
        long id = create("staf.uji01", "uji01@contoh.test");
        var userId = (String) keycloak.user("ujia.staf.uji01").get("id");
        var refreshToken = keycloak.logIn(userId, "ujia.staf.uji01");
        // Keycloak refuses: another tenant's user holds the email, which the directory cannot see.
        keycloak.createUser("ujib.lain", "baru@contoh.test", "ujib", "001");

        approve(putAs(HQ, id, """
                {"fullName": "Nama Baru", "email": "baru@contoh.test", "branchCode": "002"}"""))
                .andExpect(status().isConflict());

        var row = owner.fetchSingle("select full_name, email, branch_code from staff_member where id = ?", id);
        assertThat(row.intoList()).containsExactly("Staf Uji", "uji01@contoh.test", "001");
        var user = keycloak.user("ujia.staf.uji01");
        assertThat(attribute(user, "branch")).isEqualTo("001");
        assertThat(user).containsEntry("email", "uji01@contoh.test");
        assertThat(keycloak.canRefresh(refreshToken)).as("sessions untouched").isTrue();
        assertThat(auditRecords("ujia", "STAFF_MEMBER_UPDATED")).isZero();
    }

    // AC6: Mailpit in docker-compose

    @Test
    void dockerComposeRunsMailpitAndTheRealmSendsMailThere() throws Exception {
        var mailpit = service(composeFile(), "mailpit");
        assertThat((String) mailpit.get("image")).startsWith("axllent/mailpit");
        String realmFile = Files.readString(Path.of("../infra/keycloak/cbs-realm.json"));
        assertThat((String) JsonPath.read(realmFile, "$.smtpServer.host")).isEqualTo("mailpit");
    }

    // AC7: the Platform Operator creates a tenant's first two HQ Staff Members

    static String hqStaff(String first, String second) {
        return """
                {"members": [
                  {"username": "%s", "fullName": "HQ Satu", "email": "%s@contoh.test", "branchCode": "001"},
                  {"username": "%s", "fullName": "HQ Dua", "email": "%s@contoh.test", "branchCode": "001"}]}"""
                .formatted(first, first, second, second);
    }

    @Test
    void thePlatformOperatorCreatesTheFirstTwoHqStaffMembers() throws Exception {
        onboard(OPERATOR, "ujic", hqStaff("hq1", "hq2"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.members[*].username").value(org.hamcrest.Matchers.contains("ujic.hq1", "ujic.hq2")));

        var rows = owner.fetch("select username, branch_code, status from staff_member where tenant_id = 'ujic' order by id");
        assertThat(rows.map(r -> r.intoList())).containsExactly(
                List.of("ujic.hq1", "001", "ACTIVE"), List.of("ujic.hq2", "001", "ACTIVE"));
        for (var username : List.of("ujic.hq1", "ujic.hq2")) {
            var user = keycloak.user(username);
            assertThat(attribute(user, "tenant")).isEqualTo("ujic");
            assertThat(attribute(user, "branch")).isEqualTo("001");
            assertThat(keycloak.realmRoles((String) user.get("id"))).contains("hq");
            assertThat(keycloak.credentials((String) user.get("id"))).isEmpty();
        }
        assertThat(keycloak.messages()).hasSize(2);
    }

    @Test
    void theOnboardingIsAuditedInTheTenantWithThePlatformOperatorAsActor() throws Exception {
        onboard(OPERATOR, "ujic", hqStaff("hq1", "hq2")).andExpect(status().isCreated());

        var audit = owner.fetch("select username, actor_kind, branch_code, business_date::text, action, subject_type,"
                + " after->>'username', approval_request_id from audit_record where tenant_id = 'ujic' and id > ? order by id",
                auditBaseline);
        assertThat(audit.map(r -> r.intoList())).containsExactly(
                java.util.Arrays.asList("platform.op1", "PLATFORM_OPERATOR", null, "2022-03-04", "STAFF_MEMBER_CREATED",
                        "STAFF_MEMBER", "ujic.hq1", null),
                java.util.Arrays.asList("platform.op1", "PLATFORM_OPERATOR", null, "2022-03-04", "STAFF_MEMBER_CREATED",
                        "STAFF_MEMBER", "ujic.hq2", null));
    }

    @Test
    void onboardingIsRefusedOnceTheTenantHasAnyHqStaffMember() throws Exception {
        onboard(OPERATOR, "ujic", hqStaff("hq1", "hq2")).andExpect(status().isCreated());
        keycloak.deleteMessages();

        onboard(OPERATOR, "ujic", hqStaff("hq3", "hq4")).andExpect(status().isConflict());

        assertThat(staffCount("ujic")).isEqualTo(2);
        assertThat(keycloak.user("ujic.hq3")).isNull();
        assertThat(keycloak.messages()).isEmpty();
    }

    @Test
    void onboardingIsRefusedWhenAKeycloakUserOfTheTenantAlreadyHoldsHq() throws Exception {
        var userId = keycloak.createUser("ujic.lama", "lama@contoh.test", "ujic", "001");
        grantHq(userId);

        onboard(OPERATOR, "ujic", hqStaff("hq1", "hq2")).andExpect(status().isConflict());

        assertThat(staffCount("ujic")).isZero();
        assertThat(keycloak.user("ujic.hq1")).isNull();
    }

    /**
     * Review of #24: an onboarding whose database write and undo both failed leaves its HQ users behind;
     * retrying the same onboarding replaces them rather than answering 409 for ever.
     */
    @Test
    void retryingAFailedOnboardingReplacesItsLeftoverHqUsers() throws Exception {
        var leftovers = List.of(keycloak.createUser("ujic.hq1", "hq1@contoh.test", "ujic", "001"),
                keycloak.createUser("ujic.hq2", "hq2@contoh.test", "ujic", "001"));
        leftovers.forEach(this::grantHq);

        onboard(OPERATOR, "ujic", hqStaff("hq1", "hq2")).andExpect(status().isCreated());

        assertThat(staffCount("ujic")).isEqualTo(2);
        for (var username : List.of("ujic.hq1", "ujic.hq2")) {
            var user = keycloak.user(username);
            assertThat(leftovers).doesNotContain((String) user.get("id"));
            assertThat(keycloak.realmRoles((String) user.get("id"))).contains("hq");
        }
    }

    @Test
    void aLeftoverHqUserNotInTheRetriedOnboardingStillBlocksIt() throws Exception {
        grantHq(keycloak.createUser("ujic.hq1", "hq1@contoh.test", "ujic", "001"));

        onboard(OPERATOR, "ujic", hqStaff("hq3", "hq4")).andExpect(status().isConflict());

        assertThat(staffCount("ujic")).isZero();
        assertThat(keycloak.user("ujic.hq3")).isNull();
    }

    @Test
    void onboardingIsRefusedWhenAUserOfTheTenantHoldsHqThroughAGroup() throws Exception {
        var userId = keycloak.createUser("ujic.lama", "lama@contoh.test", "ujic", "001");
        var groupId = keycloak.createGroupWithRealmRole("uji-hq-ujic", "hq");
        try {
            keycloak.admin().put().uri("/users/{id}/groups/{group}", userId, groupId).retrieve().toBodilessEntity();

            onboard(OPERATOR, "ujic", hqStaff("hq1", "hq2")).andExpect(status().isConflict());

            assertThat(staffCount("ujic")).isZero();
            assertThat(keycloak.user("ujic.hq1")).isNull();
            assertThat(keycloak.messages()).isEmpty();
        } finally {
            keycloak.admin().delete().uri("/groups/{id}", groupId).retrieve().toBodilessEntity();
        }
    }

    @Test
    void anHqUserOfAnotherTenantDoesNotBlockOnboarding() throws Exception {
        grantHq(keycloak.createUser("ujib.hq", "hq.b@contoh.test", "ujib", "001"));

        onboard(OPERATOR, "ujic", hqStaff("hq1", "hq2")).andExpect(status().isCreated());

        assertThat(staffCount("ujic")).isEqualTo(2);
    }

    @Test
    void concurrentOnboardingsCreateOnlyOnePair() throws Exception {
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> { start.await(); return onboardStatus("hq1", "hq2"); });
            var second = pool.submit(() -> { start.await(); return onboardStatus("hq3", "hq4"); });
            start.countDown();

            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(201, 409);
        } finally {
            pool.shutdownNow();
        }
        var inDirectory = owner.fetch("select username from staff_member where tenant_id = 'ujic'").getValues(0, String.class);
        assertThat(inDirectory).hasSize(2);
        assertThat(keycloak.usersOf("ujic")).extracting(u -> (String) u.get("username"))
                .containsExactlyInAnyOrderElementsOf(inDirectory);
    }

    int onboardStatus(String first, String second) throws Exception {
        return onboard(OPERATOR, "ujic", hqStaff(first, second)).andReturn().getResponse().getStatus();
    }

    @Test
    void onboardingNeedsExactlyTwoDistinctMembers() throws Exception {
        onboard(OPERATOR, "ujic", """
                {"members": [{"username": "hq1", "fullName": "HQ", "email": "hq1@contoh.test", "branchCode": "001"}]}""")
                .andExpect(status().isBadRequest());
        onboard(OPERATOR, "ujic", hqStaff("hq1", "hq1")).andExpect(status().isBadRequest());

        assertThat(staffCount("ujic")).isZero();
        assertThat(keycloak.user("ujic.hq1")).isNull();
    }

    @Test
    void onboardingAnUnknownTenantIs404() throws Exception {
        onboard(OPERATOR, "ujiz", hqStaff("hq1", "hq2")).andExpect(status().isNotFound());
        onboard(OPERATOR, "UJI-Z", hqStaff("hq1", "hq2")).andExpect(status().isNotFound());

        assertThat(keycloak.user("ujiz.hq1")).isNull();
    }

    @Test
    void onlyThePlatformOperatorMayOnboard() throws Exception {
        onboard(HQ, "ujic", hqStaff("hq1", "hq2")).andExpect(status().isForbidden());
        onboard(TOKENS.bearer("ujic", "ujic.x", "001", "hq"), "ujic", hqStaff("hq1", "hq2")).andExpect(status().isForbidden());
        mvc.perform(post("/api/platform/tenants/{code}/hq-staff", "ujic")
                        .contentType(MediaType.APPLICATION_JSON).content(hqStaff("hq1", "hq2")))
                .andExpect(status().isUnauthorized());

        assertThat(staffCount("ujic")).isZero();
        assertThat(keycloak.user("ujic.hq1")).isNull();
        assertThat(keycloak.messages()).isEmpty();
    }

    @Test
    void whenKeycloakFailsTheOnboardingIs502AndNothingIsLeftBehind() throws Exception {
        breakSmtp(() -> onboard(OPERATOR, "ujic", hqStaff("hq1", "hq2")).andExpect(status().isBadGateway()));

        assertThat(staffCount("ujic")).isZero();
        assertThat(keycloak.user("ujic.hq1")).isNull();
        assertThat(keycloak.user("ujic.hq2")).isNull();
        assertThat(auditRecords("ujic", "STAFF_MEMBER_CREATED")).isZero();
    }

    @Test
    void whenKeycloakRefusesTheSecondMemberTheFirstIsRemovedAgain() throws Exception {
        // Keycloak refuses the second: another tenant's user holds its email, which the directory cannot see.
        keycloak.createUser("ujib.lain", "hq2@contoh.test", "ujib", "001");

        onboard(OPERATOR, "ujic", hqStaff("hq1", "hq2")).andExpect(status().isConflict());

        assertThat(staffCount("ujic")).isZero();
        assertThat(keycloak.user("ujic.hq1")).as("first member's user removed again").isNull();
        assertThat(keycloak.user("ujic.hq2")).isNull();
        assertThat(auditRecords("ujic", "STAFF_MEMBER_CREATED")).isZero();
    }

    // Helpers

    void grantHq(String userId) {
        Map<String, Object> hq = keycloak.admin().get().uri("/roles/hq").retrieve().body(Map.class);
        keycloak.admin().post().uri("/users/{id}/role-mappings/realm", userId).contentType(MediaType.APPLICATION_JSON)
                .body(List.of(hq)).retrieve().toBodilessEntity();
    }

    interface Action {
        void run() throws Exception;
    }

    /** Points the realm's SMTP server at a host that does not exist while the action runs. */
    void breakSmtp(Action action) throws Exception {
        @SuppressWarnings("unchecked")
        var smtp = new java.util.HashMap<>((Map<String, Object>) keycloak.realm().get("smtpServer"));
        var broken = new java.util.HashMap<>(smtp);
        broken.put("host", "nowhere.invalid");
        keycloak.updateRealm(Map.of("smtpServer", broken));
        try {
            action.run();
        } finally {
            keycloak.updateRealm(Map.of("smtpServer", smtp));
        }
    }

    /** Audit records of this tenant and action written since the test began; the log is append-only. */
    int auditRecords(String tenant, String action) {
        return owner.fetchCount(DSL.table("audit_record"), DSL.field("tenant_id").eq(tenant)
                .and(DSL.field("action").eq(action)).and(DSL.field("id", Long.class).gt(auditBaseline)));
    }

    static Map<String, Object> composeFile() throws Exception {
        return new Yaml().load(Files.readString(Path.of("../infra/docker-compose.yml")));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> service(Map<String, Object> compose, String name) {
        var services = (Map<String, Object>) compose.get("services");
        assertThat(services).containsKey(name);
        return (Map<String, Object>) services.get(name);
    }
}
