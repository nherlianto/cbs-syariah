package id.cbs.syariah.security;

import java.util.Optional;

/**
 * A process that acts for a tenant with no staff member, and is named in the audit log and in journals
 * (issue #21, C2). It acts only inside {@link TenantScope#runAsSystem}.
 */
public enum SystemActor {
    /** The end-of-day run. */
    EOD;

    /** The system actor this thread acts as, if any. */
    public static Optional<SystemActor> find() {
        return ThreadTenant.systemActor();
    }
}
