package id.cbs.syariah.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/** Rejects tokens that cannot identify a staff member and their branch. */
final class StaffTokenValidator implements OAuth2TokenValidator<Jwt> {

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        if (isBlank(jwt.getClaimAsString("preferred_username"))) {
            return failure("The token has no preferred_username claim");
        }
        if (isBlank(jwt.getClaimAsString(StaffJwtConverter.BRANCH_CLAIM))) {
            return failure("The token has no branch claim; the user has no branch assigned");
        }
        return OAuth2TokenValidatorResult.success();
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static OAuth2TokenValidatorResult failure(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, description, null));
    }
}
