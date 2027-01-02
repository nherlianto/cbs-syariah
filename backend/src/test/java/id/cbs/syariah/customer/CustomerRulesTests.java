package id.cbs.syariah.customer;

import static id.cbs.syariah.customer.CustomerTestData.data;
import static id.cbs.syariah.customer.CustomerTestData.person;
import static id.cbs.syariah.customer.CustomerTestData.with;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Issue #35, R4 and R12: the rules that need more than one field. */
class CustomerRulesTests {

    static final LocalDate TODAY = LocalDate.of(2020, 1, 2);

    @Test
    void aCompleteCustomerBreaksNoRule() {
        assertThat(CustomerRules.violations(data(person(1)), TODAY)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "2003-01-02, 2020-01-02, true", // 17 today
        "2003-01-03, 2020-01-02, false", // 17 tomorrow
        "2004-02-29, 2021-02-27, false",
        "2004-02-29, 2021-02-28, true", // born on 29 February: 17 on the 28th of a common year
        "1900-01-01, 2020-01-02, true",
        "1899-12-31, 2020-01-02, false",
        "2020-01-03, 2020-01-02, false" // not born yet
    })
    void theCustomerMustBe17OnTheBusinessDate(String born, LocalDate businessDate, boolean accepted) {
        var violations = CustomerRules.violations(data(with(person(1), "birthDate", born)), businessDate);

        if (accepted) {
            assertThat(violations).isEmpty();
        } else {
            assertThat(violations).containsOnlyKeys("birthDate");
        }
    }

    @Test
    void onlyIndonesiansWhoActForThemselves() {
        assertThat(CustomerRules.violations(data(with(person(1), "nationality", "MY")), TODAY)).containsOnlyKeys("nationality");
        assertThat(CustomerRules.violations(data(with(person(1), "actsForSelf", false)), TODAY)).containsOnlyKeys("actsForSelf");
    }

    @ParameterizedTest
    @CsvSource({
        "NONE, LOW, true", "NONE, MEDIUM, true", "NONE, HIGH, true",
        "PEP, LOW, false", "PEP, MEDIUM, false", "PEP, HIGH, true",
        "FAMILY_OR_ASSOCIATE, LOW, false", "FAMILY_OR_ASSOCIATE, MEDIUM, false", "FAMILY_OR_ASSOCIATE, HIGH, true"
    })
    void aPoliticallyExposedPersonIsAlwaysHighRisk(String pepStatus, String riskLevel, boolean accepted) {
        var violations = CustomerRules.violations(data(with(person(1), "pepStatus", pepStatus, "riskLevel", riskLevel)), TODAY);

        if (accepted) {
            assertThat(violations).isEmpty();
        } else {
            assertThat(violations).containsOnlyKeys("riskLevel");
        }
    }

    @Test
    void otherNeedsADescriptionAndNothingElseTakesOne() {
        assertThat(CustomerRules.violations(data(with(person(1), "sourceOfFundsOther", " ", "purposeOther", null)), TODAY))
                .containsOnlyKeys("sourceOfFundsOther", "purposeOther");
        assertThat(CustomerRules.violations(data(with(person(1), "sourceOfFunds", "SALARY", "purpose", "SAVING")), TODAY))
                .containsOnlyKeys("sourceOfFundsOther", "purposeOther");
    }

    @ParameterizedTest
    @CsvSource({
        "0001010203850001, 1985-03-02, MALE, true",
        "0001014203850001, 1985-03-02, FEMALE, true", // 40 added to the day
        "0001014203850001, 1985-03-02, MALE, false",
        "0001010203850001, 1985-03-02, FEMALE, false",
        "0001010203850001, 1985-03-03, MALE, false",
        "0001013112050001, 2005-12-31, MALE, true"
    })
    void aNikCarriesTheBirthDateAndGender(String nik, String born, String gender, boolean fits) {
        assertThat(CustomerRules.nikFits(data(with(person(1), "nik", nik, "birthDate", born, "gender", gender)))).isEqualTo(fits);
    }

    @Test
    void textIsCleanedAndBlankTextIsMissing() {
        var data = data(with(person(1), "fullName", "  Nasabah \t Uji\u00a0 1 ", "alias", "   "));

        assertThat(data.fullName()).isEqualTo("Nasabah Uji 1");
        assertThat(data.alias()).isNull();
    }

    @Test
    void valuesComeBackFromTheMapThatRequestsHold() {
        var full = data(person(1));
        var sparse = data(with(person(1), "alias", null, "currentAddress", null, "email", null, "employer", null, "netWorth", null));
        for (var data : java.util.List.of(full, sparse)) {
            var stored = CustomerTestData.JSON.readValue(CustomerTestData.JSON.writeValueAsString(CustomerValues.of(data, "001")),
                    java.util.LinkedHashMap.class);
            @SuppressWarnings("unchecked")
            var back = CustomerValues.toData(stored);
            assertThat(back).isEqualTo(data);
        }
    }

    @Test
    void nothingThatHoldsCustomerDataPrintsIt() {
        var data = data(person(1));
        for (var printed : java.util.List.of(data, data.address(), data.employer(), new Customer("0000000001", "001", data),
                new CustomerSubmission(data, null), new CustomerSearch(null, data.nik(), null, data.fullName(), data.birthDate()),
                new CustomerSummary("0000000001", CustomerType.INDIVIDUAL, data.fullName(), "001", RiskLevel.LOW),
                new CustomerPage.Row("0000000001", CustomerType.INDIVIDUAL, data.fullName(), data.birthDate(), data.nik(), null, null, "001", RiskLevel.LOW))) {
            assertThat(printed.toString()).doesNotContain("Uji").doesNotContain("0385").doesNotContain("1985");
        }
    }
}
