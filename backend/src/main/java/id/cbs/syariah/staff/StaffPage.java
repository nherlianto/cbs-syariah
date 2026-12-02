package id.cbs.syariah.staff;

import java.util.List;

/** One page of the staff directory, in id order. */
record StaffPage(List<StaffMember> content, int page, int size, long totalElements) {

    StaffPage {
        content = List.copyOf(content);
    }
}
