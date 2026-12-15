package id.cbs.syariah.staff;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

/** The Admin API client settings (issue #12, AC1). Test data is synthetic. */
class KeycloakAdminPropertiesTests {

    final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    static KeycloakAdminProperties withSecret(String secret) {
        return new KeycloakAdminProperties("http://localhost:8180", "cbs", "cbs-api-admin", secret);
    }

    @Test
    void aSecretIsAccepted() {
        assertThat(validator.validate(withSecret("rahasia-uji"))).isEmpty();
    }

    /** Spring binds an unset {@code ${CBS_KEYCLOAK_ADMIN_SECRET}} as that literal text: refuse to start. */
    @Test
    void aMissingOrUnresolvedSecretIsRefused() {
        assertThat(validator.validate(withSecret("${CBS_KEYCLOAK_ADMIN_SECRET}"))).extracting(v -> v.getPropertyPath().toString())
                .containsExactly("clientSecret");
        assertThat(validator.validate(withSecret(" "))).isNotEmpty();
    }

    @Test
    void theSecretNeverAppearsInItsText() {
        assertThat(withSecret("rahasia-uji").toString()).doesNotContain("rahasia-uji");
    }
}
