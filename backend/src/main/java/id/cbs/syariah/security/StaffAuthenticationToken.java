package id.cbs.syariah.security;

import java.util.Collection;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** A JWT authentication whose principal is the {@link StaffUser} it represents. */
public final class StaffAuthenticationToken extends JwtAuthenticationToken {

    private final StaffUser staffUser;

    StaffAuthenticationToken(Jwt jwt, StaffUser staffUser, Collection<? extends GrantedAuthority> authorities) {
        super(jwt, authorities, staffUser.username());
        this.staffUser = staffUser;
    }

    @Override
    public StaffUser getPrincipal() {
        return staffUser;
    }

    public StaffUser staffUser() {
        return staffUser;
    }
}
