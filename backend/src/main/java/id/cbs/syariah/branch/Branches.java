package id.cbs.syariah.branch;

/** Lookup of the bank's branches. */
@FunctionalInterface
public interface Branches {

    /** Whether a branch with this code exists. */
    boolean exists(String branchCode);
}
