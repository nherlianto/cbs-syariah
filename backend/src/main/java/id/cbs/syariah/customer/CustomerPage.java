package id.cbs.syariah.customer;

import java.time.LocalDate;
import java.util.List;

/** One page of a search, in name order. */
record CustomerPage(List<Row> content, int page, int size, long totalElements) {

    /** @param nik masked, all but the last 4 digits */
    record Row(String cifNumber, String fullName, LocalDate birthDate, String nik, String homeBranchCode, RiskLevel riskLevel) {

        /** Prints no customer data. */
        @Override
        public String toString() {
            return "Row[cifNumber=" + cifNumber + "]";
        }
    }

    CustomerPage {
        content = List.copyOf(content);
    }

    static String maskNik(String nik) {
        return "*".repeat(nik.length() - 4) + nik.substring(nik.length() - 4);
    }
}
