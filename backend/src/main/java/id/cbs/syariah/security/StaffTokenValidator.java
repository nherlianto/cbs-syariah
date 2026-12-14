package id.cbs.syariah.security;

import java.util.regex.Pattern;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Rejects tokens that cannot identify who is calling, carry a malformed tenant, or give the
 * Platform Operator role a tenant or branch. Whether a tenant and branch are required depends on
 * the endpoint, so {@link StaffJwtConverter} checks that.
 */
final class StaffTokenValidator implements OAuth2TokenValidator<Jwt> {

    /** The same rule as the {@code tenant_id} columns: 2-32 lower-case letters and digits, starting with a letter. */
    static final Pattern TENANT_ID = Pattern.compile("[a-z][a-z0-9]{1,31}");

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        if (isBlank(jwt.getClaimAsString("preferred_username"))) {
            return failure("The token has no preferred_username claim");
        }
        boolean hasTenant = jwt.hasClaim(StaffJwtConverter.TENANT_CLAIM);
        if (hasTenant && !isTenantIdOrBlank(jwt.getClaims().get(StaffJwtConverter.TENANT_CLAIM))) {
            return failure("The token's tenant claim is not a tenant id");
        }
        if (StaffJwtConverter.isPlatformOperator(jwt) && (hasTenant || jwt.hasClaim(StaffJwtConverter.BRANCH_CLAIM))) {
            return failure("A Platform Operator's token must not carry a tenant or branch");
        }
        return OAuth2TokenValidatorResult.success();
    }

    /** Blank is let through here so that tenant endpoints answer it like a missing tenant. */
    private static boolean isTenantIdOrBlank(Object claim) {
        return claim instanceof String tenant && (tenant.isBlank() || TENANT_ID.matcher(tenant).matches());
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static OAuth2TokenValidatorResult failure(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, description, null));
    }
}
