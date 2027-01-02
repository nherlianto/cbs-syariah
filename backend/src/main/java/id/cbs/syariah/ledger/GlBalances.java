package id.cbs.syariah.ledger;

import java.util.List;

/** The current tenant's GL balances as of now (ADR 0013). A caller that shows them applies the branch rule itself. */
public interface GlBalances {

    /**
     * The balance of every GL account and branch that ever had a journal line, zero included, by account
     * and then branch: the last closed business date's snapshot plus the lines posted since.
     *
     * @throws IllegalStateException when there is no current tenant
     */
    List<GlBalance> current();
}
