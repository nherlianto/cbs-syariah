package id.cbs.syariah.ledger;

import java.util.Map;

/** The journal template version for one transaction type and product, by role. */
record JournalTemplate(String transactionType, String product, int version, Map<String, TemplateLine> linesByRole) {

    JournalTemplate {
        linesByRole = Map.copyOf(linesByRole);
    }
}
