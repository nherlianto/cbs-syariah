package id.cbs.syariah.approval;

import java.util.List;

/** One page of Approval Requests, newest first. */
record ApprovalPage(List<ApprovalView> content, int page, int size, long totalElements) {

    ApprovalPage {
        content = List.copyOf(content);
    }
}
