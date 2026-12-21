package id.cbs.syariah.staff;

import id.cbs.syariah.security.StaffRole;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * {@link StaffAccounts} through Keycloak's Admin REST API, as the {@code cbs-api-admin} service
 * account (ADR 0012).
 *
 * <p>All tenants share one realm and that service account can change any of their users, so the
 * tenant is checked here, on every call: before each Admin API call that reads or changes a user,
 * the user's {@code tenant} attribute is checked against the caller's tenant, and a user of another
 * tenant is treated as missing. The {@code tenant} attribute and the username are written only when
 * a user is created.
 */
@Component
class KeycloakStaffAccounts implements StaffAccounts {

    private static final Logger log = LoggerFactory.getLogger(KeycloakStaffAccounts.class);
    private static final ParameterizedTypeReference<List<Map<String, Object>>> USER_LIST = new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<Map<String, Object>> USER = new ParameterizedTypeReference<>() {};
    static final String TENANT = "tenant";
    static final String BRANCH = "branch";
    /** How long the "set your password" link in the Keycloak email stays valid. */
    static final Duration SET_PASSWORD_LINK_LIFESPAN = Duration.ofHours(72);
    private static final int PAGE_SIZE = 100;

    private final RestClient admin;
    /** The realm's default role, which Keycloak maps to every new user. */
    private final String defaultRealmRole;

    @Autowired
    KeycloakStaffAccounts(KeycloakAdminProperties properties) {
        this(adminClient(properties), properties.realm());
    }

    /** For tests: {@code admin} is already based at {@code /admin/realms/<realm>} and authenticated. */
    KeycloakStaffAccounts(RestClient admin, String realm) {
        this.admin = admin;
        this.defaultRealmRole = "default-roles-" + realm.toLowerCase(Locale.ROOT);
    }

    private static RestClient adminClient(KeycloakAdminProperties properties) {
        var httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        var requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        var token = new AdminToken(RestClient.builder().requestFactory(requestFactory).build(), properties);
        return RestClient.builder()
                .requestFactory(requestFactory)
                .baseUrl(properties.baseUrl() + "/admin/realms/" + properties.realm())
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().setBearerAuth(token.get());
                    return execution.execute(request, body);
                })
                .build();
    }

    @Override
    public void create(String tenantId, List<StaffAccount> accounts) {
        Deque<Runnable> undo = new ArrayDeque<>();
        try {
            for (var account : accounts) {
                createOne(tenantId, account, undo);
            }
        } catch (RuntimeException e) {
            undoAll(undo);
            throw translate(e);
        }
        undoIfTransactionRollsBack(undo);
    }

    private void createOne(String tenantId, StaffAccount account, Deque<Runnable> undo) {
        var existing = findByUsername(account.username());
        if (existing.isPresent()) {
            // Left behind by an earlier attempt whose transaction failed after Keycloak succeeded.
            if (!ownedBy(existing.get(), tenantId)) {
                throw new DuplicateStaffMemberException("username");
            }
            var leftover = idOf(existing.get());
            if (!isUnusedLeftover(tenantId, leftover, account.roles())) {
                // Someone could already log in as it, or it holds roles not asked for: never take it over.
                throw new DuplicateStaffMemberException("username");
            }
            // Replaced rather than changed in place: the set-password link already sent for it names
            // its id, and stops working once that user is gone. Nothing to undo: it was unused.
            delete(tenantId, leftover);
        }
        var id = post(newUser(account, tenantId));
        undo.push(() -> delete(tenantId, id));
        for (var role : account.roles()) {
            grantRealmRole(tenantId, id, role, undo);
        }
        requireOwn(tenantId, id);
        admin.put()
                .uri(u -> u.path("/users/{id}/execute-actions-email")
                        .queryParam("lifespan", SET_PASSWORD_LINK_LIFESPAN.toSeconds()).build(id))
                .contentType(MediaType.APPLICATION_JSON)
                .body(List.of("UPDATE_PASSWORD"))
                .retrieve().toBodilessEntity();
    }

    @Override
    public void update(String tenantId, StaffAccount account, boolean endSessions) {
        Deque<Runnable> undo = new ArrayDeque<>();
        try {
            var found = findByUsername(account.username()).filter(user -> ownedBy(user, tenantId))
                    .orElseThrow(StaffAccountNotFoundException::new);
            var id = idOf(found);
            var before = requireOwn(tenantId, id);
            // Whether the user may log in is not the directory's to change here: it keeps its state.
            put(id, desiredState(before, account, tenantId, Boolean.TRUE.equals(before.get("enabled"))));
            undo.push(() -> restore(tenantId, id, before));
            if (endSessions) {
                requireOwn(tenantId, id);
                admin.post().uri("/users/{id}/logout", id).retrieve().toBodilessEntity();
            }
        } catch (RuntimeException e) {
            undoAll(undo);
            throw translate(e);
        }
        undoIfTransactionRollsBack(undo);
    }

    @Override
    public boolean tenantHasHqStaff(String tenantId, Set<String> retrying) {
        try {
            for (int first = 0; ; first += PAGE_SIZE) {
                int offset = first;
                var page = admin.get()
                        .uri(u -> u.path("/users").queryParam("q", TENANT + ":" + tenantId)
                                .queryParam("briefRepresentation", false)
                                .queryParam("first", offset).queryParam("max", PAGE_SIZE).build())
                        .retrieve().body(USER_LIST);
                if (page == null || page.isEmpty()) {
                    return false;
                }
                for (var user : page) {
                    if (ownedBy(user, tenantId) && holdsRealmRole(tenantId, idOf(user), StaffRole.HQ)
                            && !(retrying.contains(String.valueOf(user.get("username")))
                                    && isUnusedLeftover(tenantId, idOf(user), Set.of(StaffRole.HQ)))) {
                        return true;
                    }
                }
                if (page.size() < PAGE_SIZE) {
                    return false;
                }
            }
        } catch (RuntimeException e) {
            throw translate(e);
        }
    }

    // Users

    private Optional<Map<String, Object>> findByUsername(String username) {
        var users = admin.get()
                .uri(u -> u.path("/users").queryParam("username", username).queryParam("exact", true)
                        .queryParam("briefRepresentation", false).build())
                .retrieve().body(USER_LIST);
        return Objects.requireNonNullElse(users, List.<Map<String, Object>>of()).stream()
                .filter(user -> username.equals(user.get("username")))
                .findFirst();
    }

    /** The user's full representation, if it belongs to the tenant. */
    private Map<String, Object> requireOwn(String tenantId, String id) {
        try {
            var user = admin.get().uri("/users/{id}", id).retrieve().body(USER);
            if (user == null || !ownedBy(user, tenantId)) {
                throw new StaffAccountNotFoundException();
            }
            return user;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new StaffAccountNotFoundException();
            }
            throw e;
        }
    }

    static boolean ownedBy(Map<String, Object> user, String tenantId) {
        return List.of(tenantId).equals(attributes(user).get(TENANT));
    }

    private static String idOf(Map<String, Object> user) {
        return (String) Objects.requireNonNull(user.get("id"), "Keycloak user without an id");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> attributes(Map<String, Object> user) {
        return user.get("attributes") instanceof Map<?, ?> attributes ? (Map<String, Object>) attributes : Map.of();
    }

    private static Map<String, Object> newUser(StaffAccount account, String tenantId) {
        var user = new LinkedHashMap<String, Object>();
        user.put("username", account.username());
        user.put("email", account.email());
        user.put("firstName", account.fullName());
        user.put("enabled", true);
        user.put("emailVerified", false);
        user.put("attributes", Map.of(TENANT, List.of(tenantId), BRANCH, List.of(account.branchCode())));
        return user;
    }

    /**
     * The user as the directory says it should be. The username is left as Keycloak has it, and
     * the tenant attribute was checked to be the caller's already; neither is changed.
     */
    private static Map<String, Object> desiredState(Map<String, Object> before, StaffAccount account, String tenantId,
            boolean enabled) {
        var user = new HashMap<>(before);
        if (!account.email().equalsIgnoreCase(String.valueOf(before.get("email")))) {
            user.put("emailVerified", false);
        }
        user.put("email", account.email());
        user.put("firstName", account.fullName());
        user.put("lastName", "");
        user.put("enabled", enabled);
        var attributes = new HashMap<>(attributes(before));
        attributes.put(TENANT, List.of(tenantId));
        attributes.put(BRANCH, List.of(account.branchCode()));
        user.put("attributes", attributes);
        return user;
    }

    private String post(Map<String, Object> user) {
        URI location = admin.post().uri("/users").contentType(MediaType.APPLICATION_JSON).body(user)
                .retrieve().toBodilessEntity().getHeaders().getLocation();
        if (location == null) {
            throw new IllegalStateException("Keycloak created a user without returning its location");
        }
        var path = location.getPath();
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private void put(String id, Map<String, Object> user) {
        admin.put().uri("/users/{id}", id).contentType(MediaType.APPLICATION_JSON).body(user)
                .retrieve().toBodilessEntity();
    }

    private void restore(String tenantId, String id, Map<String, Object> before) {
        requireOwn(tenantId, id);
        put(id, before);
    }

    private void delete(String tenantId, String id) {
        requireOwn(tenantId, id);
        admin.delete().uri("/users/{id}", id).retrieve().toBodilessEntity();
    }

    /**
     * Whether a user of this tenant with no directory entry looks like one left by an earlier
     * attempt of this adapter: it is enabled, and has no credentials, no identity-provider links, no groups, no client roles, and no realm
     * roles beyond the realm's default and those the account asks for. Anything else may let
     * someone in, or hand over roles nobody asked for.
     */
    private boolean isUnusedLeftover(String tenantId, String id, Set<StaffRole> requested) {
        // This adapter creates users enabled; a disabled one was disabled on purpose.
        if (!Boolean.TRUE.equals(requireOwn(tenantId, id).get("enabled"))) {
            return false;
        }
        requireOwn(tenantId, id);
        var credentials = admin.get().uri("/users/{id}/credentials", id).retrieve().body(USER_LIST);
        if (credentials == null || !credentials.isEmpty()) {
            return false;
        }
        requireOwn(tenantId, id);
        var linked = admin.get().uri("/users/{id}/federated-identity", id).retrieve().body(USER_LIST);
        if (linked == null || !linked.isEmpty()) {
            return false;
        }
        requireOwn(tenantId, id);
        var groups = admin.get().uri("/users/{id}/groups", id).retrieve().body(USER_LIST);
        if (groups == null || !groups.isEmpty()) {
            return false;
        }
        requireOwn(tenantId, id);
        var mappings = admin.get().uri("/users/{id}/role-mappings", id).retrieve().body(USER);
        if (mappings == null) {
            return false;
        }
        if (mappings.get("clientMappings") instanceof Map<?, ?> clients && !clients.isEmpty()) {
            return false;
        }
        var allowed = new HashSet<String>();
        allowed.add(defaultRealmRole);
        requested.forEach(role -> allowed.add(realmRoleName(role)));
        var realm = mappings.get("realmMappings") instanceof List<?> list ? list : List.of();
        return realm.stream().allMatch(r -> r instanceof Map<?, ?> m && allowed.contains(m.get("name")));
    }

    // Realm roles

    private static String realmRoleName(StaffRole role) {
        return role.name().toLowerCase(Locale.ROOT);
    }

    private boolean holdsRealmRole(String tenantId, String id, StaffRole role) {
        requireOwn(tenantId, id);
        var effective = admin.get().uri("/users/{id}/role-mappings/realm/composite", id).retrieve().body(USER_LIST);
        return Objects.requireNonNullElse(effective, List.<Map<String, Object>>of()).stream()
                .anyMatch(r -> realmRoleName(role).equals(r.get("name")));
    }

    /**
     * Maps the realm role to the user unless it already is. The role is looked up among the roles
     * this client may map to the user, which needs only {@code view-users}.
     */
    private void grantRealmRole(String tenantId, String id, StaffRole role, Deque<Runnable> undo) {
        var name = realmRoleName(role);
        requireOwn(tenantId, id);
        var mapped = admin.get().uri("/users/{id}/role-mappings/realm", id).retrieve().body(USER_LIST);
        if (Objects.requireNonNullElse(mapped, List.<Map<String, Object>>of()).stream()
                .anyMatch(r -> name.equals(r.get("name")))) {
            return;
        }
        requireOwn(tenantId, id);
        var available = admin.get().uri("/users/{id}/role-mappings/realm/available", id).retrieve().body(USER_LIST);
        var representation = Objects.requireNonNullElse(available, List.<Map<String, Object>>of()).stream()
                .filter(r -> name.equals(r.get("name")))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("The realm role " + name + " cannot be mapped"));
        requireOwn(tenantId, id);
        admin.post().uri("/users/{id}/role-mappings/realm", id).contentType(MediaType.APPLICATION_JSON)
                .body(List.of(representation)).retrieve().toBodilessEntity();
        undo.push(() -> {
            requireOwn(tenantId, id);
            admin.method(org.springframework.http.HttpMethod.DELETE).uri("/users/{id}/role-mappings/realm", id)
                    .contentType(MediaType.APPLICATION_JSON).body(List.of(representation))
                    .retrieve().toBodilessEntity();
        });
    }

    // Failure handling

    private static void undoAll(Deque<Runnable> undo) {
        while (!undo.isEmpty()) {
            try {
                undo.pop().run();
            } catch (RuntimeException e) {
                // Logged without the cause's message, which may carry the user's details.
                log.error("Could not undo a Keycloak change after a failure ({}); the user may need fixing in Keycloak",
                        e.getClass().getSimpleName());
            }
        }
    }

    /** Undoes this call's changes if the directory's transaction rolls back after it returned. */
    private static void undoIfTransactionRollsBack(Deque<Runnable> undo) {
        if (undo.isEmpty() || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        var pending = new ArrayDeque<>(undo);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    undoAll(pending);
                }
            }
        });
    }

    private static RuntimeException translate(RuntimeException e) {
        if (e instanceof StaffAccountNotFoundException || e instanceof DuplicateStaffMemberException
                || e instanceof InvalidStaffMemberException) {
            return e;
        }
        if (e instanceof RestClientResponseException response && response.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
            var body = response.getResponseBodyAsString().toLowerCase(Locale.ROOT);
            return new DuplicateStaffMemberException(body.contains("username") ? "username" : "email");
        }
        if (e instanceof RestClientResponseException response && response.getStatusCode().value() == HttpStatus.BAD_REQUEST.value()) {
            // The realm's user profile refused a value; Keycloak names the field, never echoing the value.
            var body = response.getResponseBodyAsString().toLowerCase(Locale.ROOT);
            String field = body.contains("\"firstname\"") || body.contains("\"lastname\"") ? "fullName"
                    : body.contains("\"email\"") ? "email"
                    : body.contains("\"branch\"") ? "branchCode"
                    : body.contains("\"username\"") ? "username"
                    : "account";
            return new InvalidStaffMemberException(field, "was refused by Keycloak");
        }
        String status = e instanceof RestClientResponseException response ? " (HTTP " + response.getStatusCode().value() + ")" : "";
        log.warn("Keycloak Admin API call failed{}: {}", status, e.getClass().getSimpleName());
        return new StaffAccountsUnavailableException("Keycloak could not apply the change" + status, e);
    }

    /** The service account's access token, fetched with the client credentials grant and reused until shortly before it expires. */
    static final class AdminToken {

        private final RestClient http;
        private final KeycloakAdminProperties properties;
        private String value;
        private Instant renewAt = Instant.MIN;

        AdminToken(RestClient http, KeycloakAdminProperties properties) {
            this.http = http;
            this.properties = properties;
        }

        synchronized String get() {
            if (value == null || Instant.now().isAfter(renewAt)) {
                var form = new LinkedMultiValueMap<String, String>();
                form.add("grant_type", "client_credentials");
                form.add("client_id", properties.clientId());
                form.add("client_secret", properties.clientSecret());
                var response = http.post()
                        .uri(properties.baseUrl() + "/realms/" + properties.realm() + "/protocol/openid-connect/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .body(form)
                        .retrieve().body(USER);
                if (response == null || !(response.get("access_token") instanceof String accessToken)) {
                    throw new RestClientException("Keycloak returned no access token");
                }
                long lifetime = response.get("expires_in") instanceof Number n ? n.longValue() : 60;
                value = accessToken;
                renewAt = Instant.now().plusSeconds(Math.max(0, lifetime - 30));
            }
            return value;
        }
    }
}
