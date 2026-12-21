package id.cbs.syariah.staff;

/**
 * The Platform Operator may create only a tenant's first HQ Staff Members; once it has any, later
 * staff are added by the tenant's own HQ (ADR 0012).
 */
class TenantHasHqStaffException extends RuntimeException {

    TenantHasHqStaffException() {
        super("The tenant already has HQ staff members");
    }
}
