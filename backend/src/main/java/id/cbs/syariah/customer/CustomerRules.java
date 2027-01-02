package id.cbs.syariah.customer;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** Rules on a customer's data that involve more than one field or the business date. */
final class CustomerRules {

    static final int MINIMUM_AGE = 17;
    static final String INDONESIA = "ID";
    private static final LocalDate EARLIEST_BIRTH_DATE = LocalDate.of(1900, 1, 1);

    private CustomerRules() {}

    /** The broken rules, as field to message; empty when there are none. The data has passed its field constraints. */
    static Map<String, String> violations(CustomerData data, LocalDate businessDate) {
        var errors = new LinkedHashMap<String, String>();
        if (!isPossibleBirthDate(data.birthDate(), businessDate)) {
            errors.put("birthDate", "must be between " + EARLIEST_BIRTH_DATE + " and the business date");
        } else if (isTooYoung(data.birthDate(), businessDate)) {
            errors.put("birthDate", "the customer must be " + MINIMUM_AGE + " or older");
        }
        if (!INDONESIA.equals(data.nationality())) {
            errors.put("nationality", "must be " + INDONESIA + ": only Indonesian citizens can be registered for now");
        }
        if (!data.actsForSelf()) {
            errors.put("actsForSelf", "only customers who act for themselves can be registered for now");
        }
        describedExactlyWhenOther(errors, "sourceOfFundsOther", data.sourceOfFunds() == SourceOfFunds.OTHER, data.sourceOfFundsOther());
        describedExactlyWhenOther(errors, "purposeOther", data.purpose() == Purpose.OTHER, data.purposeOther());
        if (data.pepStatus() != PepStatus.NONE && data.riskLevel() != RiskLevel.HIGH) {
            errors.put("riskLevel", "must be HIGH for a politically exposed person, their family or associates");
        }
        return errors;
    }

    static boolean isPossibleBirthDate(LocalDate birthDate, LocalDate businessDate) {
        return !birthDate.isBefore(EARLIEST_BIRTH_DATE) && !birthDate.isAfter(businessDate);
    }

    static boolean isTooYoung(LocalDate birthDate, LocalDate businessDate) {
        return birthDate.plusYears(MINIMUM_AGE).isAfter(businessDate);
    }

    static void describedExactlyWhenOther(Map<String, String> errors, String field, boolean other, String description) {
        if (other && description == null) {
            errors.put(field, "is required with OTHER");
        } else if (!other && description != null) {
            errors.put(field, "is only for OTHER");
        }
    }

    /**
     * Whether the NIK carries this date of birth and gender: digits 7 to 12 are the day, month and year,
     * with 40 added to the day for women. Real NIKs exist that do not, so a mismatch is only shown.
     */
    static boolean nikFits(CustomerData data) {
        var born = data.birthDate();
        int day = born.getDayOfMonth() + (data.gender() == Gender.FEMALE ? 40 : 0);
        return data.nik().substring(6, 12).equals("%02d%02d%02d".formatted(day, born.getMonthValue(), born.getYear() % 100));
    }
}
