package id.cbs.syariah.customer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Customer data as the maps that Approval Requests and audit records hold, and back. Dates and amounts
 * are text, so that none changes on its way through JSON.
 */
final class CustomerValues {

    static final String HOME_BRANCH_CODE = "homeBranchCode";
    static final String DIFFERENT_FROM = "differentFrom";
    static final String NIK_FITS = "nikFitsBirthDateAndGender";

    private CustomerValues() {}

    static Map<String, Object> of(CustomerData data, String homeBranchCode) {
        var values = new LinkedHashMap<String, Object>();
        values.put(HOME_BRANCH_CODE, homeBranchCode);
        values.put("nik", data.nik());
        values.put("fullName", data.fullName());
        values.put("alias", data.alias());
        values.put("birthDate", data.birthDate().toString());
        values.put("birthPlace", data.birthPlace());
        values.put("gender", data.gender().name());
        values.put("maritalStatus", data.maritalStatus().name());
        values.put("nationality", data.nationality());
        values.put("motherMaidenName", data.motherMaidenName());
        values.put("address", of(data.address()));
        values.put("currentAddress", of(data.currentAddress()));
        values.put("mobileNumber", data.mobileNumber());
        values.put("email", data.email());
        values.put("occupation", data.occupation());
        values.put("employer", of(data.employer()));
        values.put("sourceOfFunds", data.sourceOfFunds().name());
        values.put("sourceOfFundsOther", data.sourceOfFundsOther());
        values.put("yearlyIncome", data.yearlyIncome().toPlainString());
        values.put("netWorth", data.netWorth() == null ? null : data.netWorth().toPlainString());
        values.put("purpose", data.purpose().name());
        values.put("purposeOther", data.purposeOther());
        values.put("actsForSelf", data.actsForSelf());
        values.put("pepStatus", data.pepStatus().name());
        values.put("riskLevel", data.riskLevel().name());
        values.put("riskReason", data.riskReason());
        return values;
    }

    /** What is asked for, with what the checker should know about it. */
    static Map<String, Object> asked(CustomerSubmission submission, String homeBranchCode) {
        var values = of(submission.customer(), homeBranchCode);
        values.put(NIK_FITS, CustomerRules.nikFits(submission.customer()));
        values.put(DIFFERENT_FROM, submission.differentFrom());
        return values;
    }

    static CustomerData toData(Map<String, Object> v) {
        return new CustomerData(text(v, "nik"), text(v, "fullName"), text(v, "alias"), LocalDate.parse(text(v, "birthDate")),
                text(v, "birthPlace"), Gender.valueOf(text(v, "gender")), MaritalStatus.valueOf(text(v, "maritalStatus")),
                text(v, "nationality"), text(v, "motherMaidenName"), toAddress(map(v, "address")), toAddress(map(v, "currentAddress")),
                text(v, "mobileNumber"), text(v, "email"), text(v, "occupation"), toEmployer(map(v, "employer")),
                SourceOfFunds.valueOf(text(v, "sourceOfFunds")), text(v, "sourceOfFundsOther"), amount(v, "yearlyIncome"),
                amount(v, "netWorth"), Purpose.valueOf(text(v, "purpose")), text(v, "purposeOther"), (Boolean) v.get("actsForSelf"),
                PepStatus.valueOf(text(v, "pepStatus")), RiskLevel.valueOf(text(v, "riskLevel")), text(v, "riskReason"));
    }

    static List<String> differentFrom(Map<String, Object> values) {
        return ((List<?>) values.get(DIFFERENT_FROM)).stream().map(String.class::cast).toList();
    }

    private static Map<String, Object> of(Address address) {
        if (address == null) {
            return null;
        }
        var values = new LinkedHashMap<String, Object>();
        values.put("street", address.street());
        values.put("kelurahan", address.kelurahan());
        values.put("kecamatan", address.kecamatan());
        values.put("city", address.city());
        values.put("province", address.province());
        values.put("postalCode", address.postalCode());
        return values;
    }

    private static Address toAddress(Map<String, Object> v) {
        return v == null ? null : new Address(text(v, "street"), text(v, "kelurahan"), text(v, "kecamatan"), text(v, "city"),
                text(v, "province"), text(v, "postalCode"));
    }

    private static Map<String, Object> of(Employer employer) {
        if (employer == null) {
            return null;
        }
        var values = new LinkedHashMap<String, Object>();
        values.put("name", employer.name());
        values.put("address", employer.address());
        values.put("phone", employer.phone());
        return values;
    }

    private static Employer toEmployer(Map<String, Object> v) {
        return v == null ? null : new Employer(text(v, "name"), text(v, "address"), text(v, "phone"));
    }

    private static String text(Map<String, Object> values, String key) {
        return (String) values.get(key);
    }

    private static BigDecimal amount(Map<String, Object> values, String key) {
        var text = text(values, key);
        return text == null ? null : new BigDecimal(text);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Map<String, Object> values, String key) {
        return (Map<String, Object>) values.get(key);
    }
}
