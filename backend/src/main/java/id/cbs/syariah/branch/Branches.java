package id.cbs.syariah.branch;

/** Lookup of the current tenant's branches. */
@FunctionalInterface
public interface Branches {

    /** Whether the current tenant has a branch with this code; never true without a tenant. */
    boolean exists(String branchCode);
}
