package id.cbs.syariah.security;

import java.util.Locale;
import java.util.Optional;

/** Staff roles, matching the realm roles configured in Keycloak. */
public enum StaffRole {
    TELLER,
    SUPERVISOR,
    BACKOFFICE,
    HQ,
    ACCOUNTING,
    DPS;

    /** The Spring Security authority for this role, e.g. {@code ROLE_TELLER}. */
    public String authority() {
        return "ROLE_" + name();
    }

    static Optional<StaffRole> fromRealmRole(String realmRole) {
        try {
            return Optional.of(valueOf(realmRole.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
