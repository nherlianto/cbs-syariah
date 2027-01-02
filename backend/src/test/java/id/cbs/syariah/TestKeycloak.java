package id.cbs.syariah;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

/**
 * Keycloak with the dev realm ({@code infra/keycloak/cbs-realm.json}) imported, and Mailpit as
 * its SMTP server under the same host name the realm names ({@code mailpit}), both in containers.
 * The {@code cbs-api-admin} client secret is a random value passed through the
 * {@code CBS_API_ADMIN_SECRET} environment variable, as in docker-compose.
 *
 * <p>Register it on a Spring test with {@code TestKeycloak.SHARED.register(registry)}. The
 * test's own checks use the master realm's bootstrap admin, never the backend's client.
 */
public final class TestKeycloak {

    public static final String REALM = "cbs";
    public static final String ADMIN_CLIENT_ID = "cbs-api-admin";
    static final Path REALM_FILE = Path.of("../infra/keycloak/cbs-realm.json");

    /** One pair of containers for every test class that needs Keycloak. */
    public static final TestKeycloak SHARED = new TestKeycloak();

    private final String adminSecret = UUID.randomUUID().toString();
    private final Network network = Network.newNetwork();
    private final GenericContainer<?> mailpit = new GenericContainer<>("axllent/mailpit:v1.27")
            .withNetwork(network)
            .withNetworkAliases("mailpit")
            .withExposedPorts(8025)
            .waitingFor(Wait.forHttp("/api/v1/messages").forPort(8025).withStartupTimeout(Duration.ofMinutes(3)));
    private final GenericContainer<?> keycloak = new GenericContainer<>("quay.io/keycloak/keycloak:26.4")
            .withNetwork(network)
            .withExposedPorts(8080)
            .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
            .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "admin")
            .withEnv("CBS_API_ADMIN_SECRET", adminSecret)
            .withCopyFileToContainer(MountableFile.forHostPath(REALM_FILE), "/opt/keycloak/data/import/cbs-realm.json")
            .withCommand("start-dev", "--import-realm")
            .waitingFor(Wait.forHttp("/realms/" + REALM).forPort(8080).withStartupTimeout(Duration.ofMinutes(3)));

    private final RestClient http = RestClient.create();
    private String masterToken;
    private Instant masterTokenExpiry = Instant.MIN;

    private TestKeycloak() {
        mailpit.start();
        keycloak.start();
    }

    public void register(DynamicPropertyRegistry registry) {
        registry.add("cbs.keycloak.admin.url", this::url);
        registry.add("cbs.keycloak.admin.realm", () -> REALM);
        registry.add("cbs.keycloak.admin.client-id", () -> ADMIN_CLIENT_ID);
        registry.add("cbs.keycloak.admin.client-secret", () -> adminSecret);
    }

    public String url() {
        return "http://" + keycloak.getHost() + ":" + keycloak.getMappedPort(8080);
    }

    /** The value passed to Keycloak in {@code CBS_API_ADMIN_SECRET}. */
    public String adminSecret() {
        return adminSecret;
    }

    // Admin API as the master realm's bootstrap admin, for arranging and checking only.

    public RestClient admin() {
        return RestClient.builder()
                .baseUrl(url() + "/admin/realms/" + REALM)
                .defaultHeader("Authorization", "Bearer " + masterToken())
                .build();
    }

    private synchronized String masterToken() {
        if (Instant.now().isAfter(masterTokenExpiry)) {
            var form = new LinkedMultiValueMap<String, String>();
            form.add("grant_type", "password");
            form.add("client_id", "admin-cli");
            form.add("username", "admin");
            form.add("password", "admin");
            String body = http.post().uri(url() + "/realms/master/protocol/openid-connect/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(String.class);
            masterToken = JsonPath.read(body, "$.access_token");
            masterTokenExpiry = Instant.now().plusSeconds(30);
        }
        return masterToken;
    }

    /** The user with exactly this username, as the Admin API returns it, or {@code null}. */
    public Map<String, Object> user(String username) {
        List<Map<String, Object>> users = admin().get()
                .uri(u -> u.path("/users").queryParam("username", username).queryParam("exact", true).build())
                .retrieve().body(List.class);
        return users == null || users.isEmpty() ? null : users.get(0);
    }

    @SuppressWarnings("unchecked")
    public static String attribute(Map<String, Object> user, String name) {
        var attributes = (Map<String, List<String>>) user.getOrDefault("attributes", Map.of());
        var values = attributes.getOrDefault(name, List.of());
        return values.isEmpty() ? null : values.get(0);
    }

    /** Creates a user directly in Keycloak, bypassing the backend, and returns its id. */
    public String createUser(String username, String email, String tenant, String branch) {
        var location = admin().post().uri("/users").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("username", username, "email", email, "enabled", true,
                        "attributes", Map.of("tenant", List.of(tenant), "branch", List.of(branch))))
                .retrieve().toBodilessEntity().getHeaders().getLocation();
        return idFrom(location);
    }

    static String idFrom(URI location) {
        var path = location.getPath();
        return path.substring(path.lastIndexOf('/') + 1);
    }

    public void setAttribute(String userId, String name, String value) {
        Map<String, Object> user = admin().get().uri("/users/{id}", userId).retrieve().body(Map.class);
        @SuppressWarnings("unchecked")
        var attributes = new java.util.HashMap<>((Map<String, Object>) user.getOrDefault("attributes", Map.of()));
        attributes.put(name, List.of(value));
        user.put("attributes", attributes);
        admin().put().uri("/users/{id}", userId).contentType(MediaType.APPLICATION_JSON).body(user)
                .retrieve().toBodilessEntity();
    }

    public void setEnabled(String userId, boolean enabled) {
        Map<String, Object> user = admin().get().uri("/users/{id}", userId).retrieve().body(Map.class);
        user.put("enabled", enabled);
        admin().put().uri("/users/{id}", userId).contentType(MediaType.APPLICATION_JSON).body(user)
                .retrieve().toBodilessEntity();
    }

    /** Creates a group holding the realm role and returns its id. */
    public String createGroupWithRealmRole(String name, String role) {
        var location = admin().post().uri("/groups").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("name", name)).retrieve().toBodilessEntity().getHeaders().getLocation();
        var groupId = idFrom(location);
        Map<String, Object> representation = admin().get().uri("/roles/{role}", role).retrieve().body(Map.class);
        admin().post().uri("/groups/{id}/role-mappings/realm", groupId).contentType(MediaType.APPLICATION_JSON)
                .body(List.of(representation)).retrieve().toBodilessEntity();
        return groupId;
    }

    /** Every user whose {@code tenant} attribute is the tenant. */
    public List<Map<String, Object>> usersOf(String tenant) {
        return admin().get()
                .uri(u -> u.path("/users").queryParam("q", "tenant:" + tenant).queryParam("max", 1000).build())
                .retrieve().body(List.class);
    }

    /** Realm role names mapped directly to the user. */
    public List<String> realmRoles(String userId) {
        List<Map<String, Object>> roles = admin().get().uri("/users/{id}/role-mappings/realm", userId)
                .retrieve().body(List.class);
        return roles.stream().map(r -> (String) r.get("name")).toList();
    }

    public List<Map<String, Object>> credentials(String userId) {
        return admin().get().uri("/users/{id}/credentials", userId).retrieve().body(List.class);
    }

    public int sessionCount(String userId) {
        return admin().get().uri("/users/{id}/sessions", userId).retrieve().body(List.class).size();
    }

    /**
     * Gives the user a password and logs them in through the realm's {@code admin-cli} client, so
     * they have a Keycloak session; returns the refresh token.
     */
    public String logIn(String userId, String username) {
        var password = "Uji-" + UUID.randomUUID();
        admin().put().uri("/users/{id}/reset-password", userId).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("type", "password", "value", password, "temporary", false))
                .retrieve().toBodilessEntity();
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "password");
        form.add("client_id", "admin-cli");
        form.add("username", username);
        form.add("password", password);
        String body = http.post().uri(url() + "/realms/" + REALM + "/protocol/openid-connect/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(String.class);
        return JsonPath.read(body, "$.refresh_token");
    }

    /** Whether the refresh token still gets a new access token. */
    public boolean canRefresh(String refreshToken) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "refresh_token");
        form.add("client_id", "admin-cli");
        form.add("refresh_token", refreshToken);
        return http.post().uri(url() + "/realms/" + REALM + "/protocol/openid-connect/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                .exchange((request, response) -> response.getStatusCode().is2xxSuccessful());
    }

    /** Deletes every user whose {@code tenant} attribute is one of these tenants. */
    public void deleteUsersOf(String... tenants) {
        for (var tenant : tenants) {
            List<Map<String, Object>> users = admin().get()
                    .uri(u -> u.path("/users").queryParam("q", "tenant:" + tenant).queryParam("max", 1000).build())
                    .retrieve().body(List.class);
            for (var user : users) {
                admin().delete().uri("/users/{id}", user.get("id")).retrieve().toBodilessEntity();
            }
        }
    }

    public Map<String, Object> realm() {
        return admin().get().uri("").retrieve().body(Map.class);
    }

    public void updateRealm(Map<String, Object> changes) {
        admin().put().uri("").contentType(MediaType.APPLICATION_JSON).body(changes).retrieve().toBodilessEntity();
    }

    // Mailpit

    private String mailpitUrl() {
        return "http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025);
    }

    /** Messages Mailpit caught, newest first, as its API returns them. */
    public List<Map<String, Object>> messages() {
        String body = http.get().uri(mailpitUrl() + "/api/v1/messages").retrieve().body(String.class);
        return JsonPath.read(body, "$.messages[*]");
    }

    /** The plain-text body of a caught message. */
    public String messageText(String messageId) {
        String body = http.get().uri(mailpitUrl() + "/api/v1/message/{id}", messageId).retrieve().body(String.class);
        return JsonPath.read(body, "$.Text");
    }

    /** The HTML body of a caught message, which most mail programs show. */
    public String messageHtml(String messageId) {
        String body = http.get().uri(mailpitUrl() + "/api/v1/message/{id}", messageId).retrieve().body(String.class);
        return JsonPath.read(body, "$.HTML");
    }

    public void deleteMessages() {
        http.delete().uri(mailpitUrl() + "/api/v1/messages").retrieve().toBodilessEntity();
    }
}
