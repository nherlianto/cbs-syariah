package id.cbs.syariah.customer;

import java.time.LocalDate;
import java.util.List;

/** One page of a search, in name order. */
record CustomerPage(List<Row> content, int page, int size, long totalElements) {

    /**
     * @param birthDate of an individual
     * @param nik of an individual; masked, all but the last 4 digits
     * @param legalForm of an entity
     * @param npwp of an entity; masked like the NIK
     */
    record Row(String cifNumber, CustomerType customerType, String fullName, LocalDate birthDate, String nik, LegalForm legalForm,
            String npwp, String homeBranchCode, RiskLevel riskLevel) {

        /** Prints no customer data. */
        @Override
        public String toString() {
            return "Row[cifNumber=" + cifNumber + "]";
        }
    }

    CustomerPage {
        content = List.copyOf(content);
    }

    static String mask(String number) {
        return number == null ? null : "*".repeat(number.length() - 4) + number.substring(number.length() - 4);
    }
}
