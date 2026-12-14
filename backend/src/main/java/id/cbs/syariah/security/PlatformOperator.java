package id.cbs.syariah.security;

import java.util.Objects;

/**
 * An authenticated Platform Operator (ADR 0008, ADR 0012). Belongs to no tenant, so its
 * transactions see no tenant rows, and it is accepted only on {@code /api/platform/**}.
 *
 * @param username the Keycloak username
 * @param fullName display name
 */
public record PlatformOperator(String username, String fullName) {

    public PlatformOperator {
        Objects.requireNonNull(username, "username");
    }
}
