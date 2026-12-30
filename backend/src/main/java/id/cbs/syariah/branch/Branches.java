package id.cbs.syariah.branch;

/** Lookup of the current tenant's branches. */
@FunctionalInterface
public interface Branches {

    /**
     * Whether the current tenant has a branch with this code; never true for {@code null}.
     *
     * @throws IllegalStateException when there is no current tenant, whatever the code
     */
    boolean exists(String branchCode);
}
