package id.cbs.syariah.security;

import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** A JWT authentication of a {@link PlatformOperator}; its only authority is {@code ROLE_PLATFORM_OPERATOR}. */
public final class PlatformOperatorAuthenticationToken extends JwtAuthenticationToken {

    private final PlatformOperator operator;

    PlatformOperatorAuthenticationToken(Jwt jwt, PlatformOperator operator) {
        super(jwt, List.of(new SimpleGrantedAuthority(StaffRole.PLATFORM_OPERATOR.authority())), operator.username());
        this.operator = operator;
    }

    @Override
    public PlatformOperator getPrincipal() {
        return operator;
    }
}
