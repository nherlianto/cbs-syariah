package id.cbs.syariah.ledger;

import java.util.List;

/** One page of journals, newest (highest number) first. */
record JournalPage(List<JournalView> content, int page, int size, long totalElements) {

    JournalPage {
        content = List.copyOf(content);
    }
}
