package id.cbs.syariah.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StaffTokenValidatorTests {

    final TestTokens tokens = new TestTokens();
    final StaffTokenValidator validator = new StaffTokenValidator();

    @Test
    void acceptsAStaffTokenWithTenantAndBranch() {
        assertThat(validator.validate(tokens.jwt(c -> {})).hasErrors()).isFalse();
    }

    @Test
    void acceptsAPlatformOperatorTokenWithoutTenantOrBranch() {
        assertThat(validator.validate(tokens.platformOperatorJwt(c -> {})).hasErrors()).isFalse();
    }

    @Test
    void rejectsTokensWithoutAUsername() {
        assertThat(validator.validate(tokens.jwt(c -> c.claims(m -> m.remove("preferred_username")))).hasErrors())
                .isTrue();
    }

    /** A Platform Operator belongs to no tenant; a token that says otherwise is misconfigured. */
    @Test
    void rejectsPlatformOperatorTokensThatCarryATenantOrBranch() {
        assertThat(validator.validate(tokens.platformOperatorJwt(c -> c.claim("tenant", "ujia"))).hasErrors()).isTrue();
        assertThat(validator.validate(tokens.platformOperatorJwt(c -> c.claim("branch", "001"))).hasErrors()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"UJIA", "1uji", "u", "uji a", "uji'a", "uji-a", "a23456789012345678901234567890123"})
    void rejectsTenantClaimsThatAreNotATenantId(String tenant) {
        assertThat(validator.validate(tokens.jwt(c -> c.claim("tenant", tenant))).hasErrors()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ua", "bprsa", "a2345678901234567890123456789012"})
    void acceptsTenantIdsOfTwoToThirtyTwoLowerCaseLettersAndDigits(String tenant) {
        assertThat(validator.validate(tokens.jwt(c -> c.claim("tenant", tenant))).hasErrors()).isFalse();
    }

    @Test
    void rejectsATenantClaimThatIsNotAString() {
        assertThat(validator.validate(tokens.jwt(c -> c.claim("tenant", List.of("ujia", "ujib")))).hasErrors()).isTrue();
        assertThat(validator.validate(tokens.jwt(c -> c.claim("tenant", Map.of("id", "ujia")))).hasErrors()).isTrue();
    }
}
