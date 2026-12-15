package id.cbs.syariah.staff;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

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
        assertThat(validator.validate(withSecret(null))).isNotEmpty();
    }

    final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(StaffConfig.class)
            .withPropertyValues("cbs.keycloak.admin.url=http://localhost:8180", "cbs.keycloak.admin.realm=cbs",
                    "cbs.keycloak.admin.client-id=cbs-api-admin");

    @Test
    void theApplicationDoesNotStartWithAnUnsetSecret() {
        context.withPropertyValues("cbs.keycloak.admin.client-secret=${CBS_KEYCLOAK_ADMIN_SECRET_NOT_SET_IN_TESTS}")
                .run(started -> assertThat(started).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("clientSecret"));
        context.run(started -> assertThat(started).hasFailed());
        context.withPropertyValues("cbs.keycloak.admin.client-secret=rahasia-uji")
                .run(started -> assertThat(started).hasNotFailed());
    }

    @Test
    void theSecretNeverAppearsInItsText() {
        assertThat(withSecret("rahasia-uji").toString()).doesNotContain("rahasia-uji");
    }
}
