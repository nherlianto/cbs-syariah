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
    DPS,
    /**
     * Onboards tenants and runs the platform (ADR 0008). Belongs to no tenant, so it is never held
     * by a {@link StaffUser}: its tokens become a {@link PlatformOperator} and reach only
     * {@code /api/platform/**}.
     */
    PLATFORM_OPERATOR;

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
