package id.cbs.syariah.staff;

import id.cbs.syariah.security.PlatformOperator;
import id.cbs.syariah.security.PlatformTenantScope;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * The Platform Operator creates a new tenant's first two HQ Staff Members (ADR 0012). This is the
 * one place a tenant comes from a request path rather than a token: the Platform Operator belongs
 * to no tenant, and {@link PlatformTenantScope} admits only them.
 */
@Service
class HqStaffOnboarding {

    /** The rule of the {@code tenant_id} columns. */
    private static final Pattern TENANT_ID = Pattern.compile("[a-z][a-z0-9]{1,31}");

    private final PlatformTenantScope scope;
    private final StaffDirectory directory;

    HqStaffOnboarding(PlatformTenantScope scope, StaffDirectory directory) {
        this.scope = scope;
        this.directory = directory;
    }

    List<StaffMember> createFirstHqStaff(String tenantId, List<NewStaffMember> members, PlatformOperator operator) {
        if (tenantId == null || !TENANT_ID.matcher(tenantId).matches()) {
            throw new UnknownTenantException();
        }
        return scope.callInTenant(tenantId, () -> directory.createFirstHqStaff(tenantId, members, operator));
    }
}
