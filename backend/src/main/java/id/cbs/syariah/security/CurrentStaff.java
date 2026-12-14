package id.cbs.syariah.security;

import java.util.Optional;
import org.springframework.security.core.context.SecurityContextHolder;

/** Access to the staff member making the current request. */
public final class CurrentStaff {

    private CurrentStaff() {}

    public static Optional<StaffUser> find() {
        return SecurityContextHolder.getContext().getAuthentication() instanceof StaffAuthenticationToken token
                ? Optional.of(token.staffUser())
                : Optional.empty();
    }

    /** The current staff member; throws if the request is not authenticated as staff. */
    public static StaffUser get() {
        return find().orElseThrow(() -> new IllegalStateException("No authenticated staff member"));
    }
}
