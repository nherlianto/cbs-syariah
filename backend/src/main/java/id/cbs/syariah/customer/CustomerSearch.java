package id.cbs.syariah.customer;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * What to look for. All criteria given must match; at least one besides the date of birth is needed.
 *
 * @param name the first letters of the full name, in any case
 */
record CustomerSearch(
        @Pattern(regexp = Customer.CIF_NUMBER, message = Customer.CIF_NUMBER_MESSAGE) String cifNumber,
        @Pattern(regexp = CustomerData.NIK, message = CustomerData.NIK_MESSAGE) String nik,
        @Size(min = 3, max = CustomerData.MAX_NAME_LENGTH)
                @Pattern(regexp = Text.NO_CONTROL_CHARACTERS, message = Text.NO_CONTROL_CHARACTERS_MESSAGE)
                String name,
        @JsonDeserialize(using = Strict.Date.class) LocalDate birthDate) {

    CustomerSearch {
        cifNumber = Text.clean(cifNumber);
        nik = Text.clean(nik);
        name = Text.clean(name);
    }

    boolean hasCriterion() {
        return cifNumber != null || nik != null || name != null;
    }

    /** The criteria for the audit log, with only the last 4 digits of the NIK. */
    Map<String, Object> asAuditValues(int page, int size) {
        var values = new LinkedHashMap<String, Object>();
        if (cifNumber != null) {
            values.put("cifNumber", cifNumber);
        }
        if (nik != null) {
            values.put("nik", CustomerPage.maskNik(nik));
        }
        if (name != null) {
            values.put("name", name);
        }
        if (birthDate != null) {
            values.put("birthDate", birthDate.toString());
        }
        values.put("page", page);
        values.put("size", size);
        return values;
    }

    /** Prints no customer data. */
    @Override
    public String toString() {
        return "CustomerSearch[...]";
    }
}
