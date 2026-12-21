package id.cbs.syariah.staff;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How the backend reaches Keycloak's Admin API (ADR 0012): the confidential {@code cbs-api-admin}
 * client, whose service account holds only {@code manage-users}, {@code view-users} and
 * {@code query-users}. The secret comes from the environment ({@code CBS_KEYCLOAK_ADMIN_SECRET}).
 *
 * @param url Keycloak's base URL, e.g. {@code http://localhost:8180}
 * @param realm the realm all tenants share
 * @param clientId the admin client
 * @param clientSecret the admin client's secret; never logged. An unset environment variable binds
 *     as the literal {@code ${...}}, which is refused so the backend does not start without it
 */
@Validated
@ConfigurationProperties("cbs.keycloak.admin")
record KeycloakAdminProperties(
        @NotBlank @Pattern(regexp = "https?://[^\\s?#]+") String url,
        @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]+") String realm,
        @NotBlank String clientId,
        @NotBlank @Pattern(regexp = "(?s)(?!\\$\\{).*", message = "is an unresolved placeholder; set CBS_KEYCLOAK_ADMIN_SECRET")
                String clientSecret) {

    String baseUrl() {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    @Override
    public String toString() {
        return "KeycloakAdminProperties[url=" + url + ", realm=" + realm + ", clientId=" + clientId
                + ", clientSecret=[REDACTED]]";
    }
}
