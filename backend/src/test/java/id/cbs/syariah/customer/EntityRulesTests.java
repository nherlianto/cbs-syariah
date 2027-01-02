package id.cbs.syariah.customer;

import static id.cbs.syariah.customer.CustomerTestData.nik;
import static id.cbs.syariah.customer.EntityTestData.COMMISSIONER;
import static id.cbs.syariah.customer.EntityTestData.DIRECTOR;
import static id.cbs.syariah.customer.EntityTestData.at;
import static id.cbs.syariah.customer.EntityTestData.beneficialOwner;
import static id.cbs.syariah.customer.EntityTestData.changing;
import static id.cbs.syariah.customer.EntityTestData.commissioner;
import static id.cbs.syariah.customer.EntityTestData.data;
import static id.cbs.syariah.customer.EntityTestData.director;
import static id.cbs.syariah.customer.EntityTestData.entity;
import static id.cbs.syariah.customer.EntityTestData.map;
import static id.cbs.syariah.customer.EntityTestData.owner;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Issue #42, R3 to R9, R14 and R15: the rules that need more than one field. */
class EntityRulesTests {

    static final LocalDate TODAY = LocalDate.of(2020, 1, 2);

    static Map<String, String> violations(Map<String, Object> entity) {
        return EntityRules.violations(data(entity), TODAY);
    }

    static Map<String, String> violations(Object... changes) {
        return violations(changing(entity(1), changes));
    }

    static void expect(Map<String, String> violations, String field) {
        if (field == null) {
            assertThat(violations).isEmpty();
        } else {
            assertThat(violations).containsOnlyKeys(field);
        }
    }

    // R3: identity

    @ParameterizedTest
    @EnumSource(LegalForm.class)
    void everyLegalFormCanBeRegistered(LegalForm form) {
        var owners = form.listsOwners() ? entity(1).get("owners") : List.of();

        assertThat(violations("legalForm", form.name(), "owners", owners)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"2020-01-01, true", "2020-01-02, true", "2020-01-03, false", "1800-01-01, true", "1799-12-31, false"})
    void datesAreNotAfterTheBusinessDate(String date, boolean accepted) {
        for (var field : List.of("establishedOn", "deedDate", "amendmentDate", "ownersStatedOn", "licences[0].issuedOn")) {
            expect(violations(field, date), accepted ? null : field);
        }
    }

    @Test
    void anAmendmentHasANumberAndADate() {
        expect(violations("amendmentNumber", null), "amendmentNumber");
        expect(violations("amendmentDate", null), "amendmentDate");
        assertThat(violations("amendmentNumber", null, "amendmentDate", null)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"PT, true", "PT_PERORANGAN, true", "KOPERASI, true", "YAYASAN, true", "PERKUMPULAN, true", "CV, false", "FIRMA, false"})
    void onlyACvOrFirmaMayBeWithoutARegistration(LegalForm form, boolean needed) {
        var owners = form.listsOwners() ? entity(1).get("owners") : List.of();

        expect(violations("legalForm", form.name(), "owners", owners, "registrationNumber", null), needed ? "registrationNumber" : null);
    }

    @Test
    void otherIsDescribedAndNothingElseIs() {
        expect(violations("licences[0].typeOther", null), "licences[0].typeOther");
        expect(violations("licences[0].type", "NIB"), "licences[0].typeOther");
        expect(violations("sourceOfFundsOther", null), "sourceOfFundsOther");
        expect(violations("sourceOfFunds", "REVENUE"), "sourceOfFundsOther");
        expect(violations("purposeOther", null), "purposeOther");
        expect(violations("purpose", "SAVING"), "purposeOther");
        expect(violations("people[0].beneficialOwner.sourceOfFundsOther", null), "people[0].beneficialOwner.sourceOfFundsOther");
        expect(violations("people[0].beneficialOwner.sourceOfFunds", "SALARY"), "people[0].beneficialOwner.sourceOfFundsOther");
    }

    /** Otherwise every such name would be a possible duplicate of every other. */
    @Test
    void aNameAndALicenceNumberContainALetterOrDigit() {
        expect(violations("name", "-- .."), "name");
        expect(violations("licences[0].number", "//"), "licences[0].number");
    }

    // R4: roles

    @Test
    void oneMemberOfManagementOneRepresentativeAndOneBeneficialOwnerAreNeeded() {
        assertThat(violations("owners", List.of(owner("PERSON", DIRECTOR, "100")), "people", List.of(director()))).isEmpty();

        // The director keeps one role less each time; the representative then acts by power of attorney.
        var byPower = map("basis", "POWER_OF_ATTORNEY", "powerNumber", "1", "powerDate", "2019-01-01", "mobileNumber", "080000000002");
        expect(violations("people", List.of(at(at(director(), "management", null), "representative", byPower))), "people");
        expect(violations("people[0].representative", null), "people");
        assertThat(violations("people[0].beneficialOwner", null)).containsKey("people");
    }

    @Test
    void everyPersonHasARoleAndIsListedOnce() {
        expect(violations("people[1].management", null), "people[1]");
        expect(violations("people[1].nik", DIRECTOR), "people[1].nik");
    }

    // R5: ages

    @ParameterizedTest
    @CsvSource({"2003-01-02, true", "2003-01-03, false"})
    void managementAndRepresentativesAre17(String born, boolean accepted) {
        expect(violations("people[1].birthDate", born), accepted ? null : "people[1].birthDate");
        var representative = map("basis", "POWER_OF_ATTORNEY", "powerNumber", "1", "powerDate", "2019-01-01", "mobileNumber", "080000000002");
        expect(violations("people[1].management", null, "people[1].representative", representative, "people[1].birthDate", born),
                accepted ? null : "people[1].birthDate");
    }

    @Test
    void aBeneficialOwnerMayBeYounger() {
        var child = changing(commissioner(), "management", null, "beneficialOwner", beneficialOwner(), "birthDate", "2020-01-02");

        expect(violations("people[1]", child), null);
        expect(violations("people[1]", at(child, "birthDate", "2020-01-03")), "people[1].birthDate");
        expect(violations("people[1]", at(child, "birthDate", "1899-12-31")), "people[1].birthDate");
    }

    // R6: authority

    @Test
    void whoActsByPositionIsInManagement() {
        var representative = map("basis", "POSITION", "powerNumber", null, "powerDate", null, "mobileNumber", "080000000002");

        expect(violations("people[1].management", null, "people[1].representative", representative), "people[1].representative.basis");
        expect(violations("people[0].representative.powerNumber", "1"), "people[0].representative.powerNumber");
        expect(violations("people[0].representative.powerDate", "2019-01-01"), "people[0].representative.powerDate");
    }

    @Test
    void aPowerOfAttorneyHasANumberAndADate() {
        var place = "people[0].representative.";
        Object[] complete = {place + "basis", "POWER_OF_ATTORNEY", place + "powerNumber", "7", place + "powerDate", "2020-01-02"};
        var entity = changing(entity(1), complete);

        expect(violations(entity), null);
        expect(violations(at(entity, place + "powerNumber", null)), place + "powerNumber");
        expect(violations(at(entity, place + "powerDate", null)), place + "powerDate");
        expect(violations(at(entity, place + "powerDate", "2020-01-03")), place + "powerDate");
    }

    // R7: basis

    /** A koperasi, which lists no owners, so that only the bases count. */
    static Map<String, Object> koperasi(Object... changes) {
        return changing(changing(entity(1), "legalForm", "KOPERASI", "owners", List.of()), changes);
    }

    @Test
    void positionIsOnlyForManagementAndOnlyWhenNobodyQualifies() {
        var basis = "people[0].beneficialOwner.basis";

        expect(violations(koperasi(basis, "POSITION")), null);
        expect(violations(koperasi(basis, "POSITION", "people[1].beneficialOwner", beneficialOwner())), basis);
        expect(violations(koperasi(basis, "POSITION", "people[1].beneficialOwner", at(beneficialOwner(), "basis", "CONTROL"))), basis);
        expect(violations(koperasi(basis, "POSITION", "people[1].beneficialOwner", at(beneficialOwner(), "basis", "POSITION"))), null);
        // The director owns 80%, which is ownership.
        expect(violations(basis, "POSITION"), basis);
        // Not in management.
        var outsider = changing(commissioner(), "management", null, "beneficialOwner", at(beneficialOwner(), "basis", "POSITION"));
        expect(violations(koperasi("people[0].beneficialOwner", null, "people[1]", outsider)), "people[1].beneficialOwner.basis");
    }

    @Test
    void controlIsDescribed() {
        Object[] control = {"people[0].beneficialOwner.basis", "CONTROL"};

        expect(violations(changing(entity(1), control)), null);
        expect(violations(at(changing(entity(1), control), "people[0].beneficialOwner.description", null)),
                "people[0].beneficialOwner.description");
        assertThat(violations("people[0].beneficialOwner.description", null)).isEmpty();
    }

    // R8: owners

    @ParameterizedTest
    @CsvSource({"25, true", "25.01, false", "60, false"})
    void aPersonWithMoreThan25PercentIsABeneficialOwner(String percentage, boolean accepted) {
        var rest = new java.math.BigDecimal("100").subtract(new java.math.BigDecimal(percentage)).toPlainString();
        var owners = List.of(owner("PERSON", DIRECTOR, rest), owner("PERSON", COMMISSIONER, percentage));

        expect(violations("owners", owners), accepted ? null : "owners[1].percentage");
        assertThat(violations("owners", owners, "people[1].beneficialOwner", beneficialOwner())).isEmpty();
    }

    /** Two small shares would hide that the commissioner owns 40%, whatever type the second has. */
    @ParameterizedTest
    @ValueSource(strings = {"PERSON", "ENTITY"})
    void anOwnerIsListedOnce(String type) {
        expect(violations("owners", List.of(owner("PERSON", DIRECTOR, "60"), owner("PERSON", COMMISSIONER, "20"),
                owner(type, COMMISSIONER, "20"))), "owners[2].identityNumber");
    }

    @Test
    void anOwningEntityNeedsNoBeneficialOwnerButTheCheckerIsTold() {
        var owners = List.of(owner("ENTITY", EntityTestData.npwp(8), "25.01"), owner("ENTITY", EntityTestData.npwp(9), "25"),
                owner("PERSON", DIRECTOR, "49.99"));
        var entity = at(entity(1), "owners", owners);

        expect(violations(entity), null);
        assertThat(EntityRules.entityOwnersWithEnough(data(entity))).containsExactly("Pemilik 0008");
    }

    @ParameterizedTest
    @CsvSource({"99.89, false", "99.90, true", "100, true", "100.10, true", "100.11, false"})
    void percentagesAddUpTo100WithinRounding(String total, boolean accepted) {
        var rest = new java.math.BigDecimal(total).subtract(new java.math.BigDecimal("20")).toPlainString();

        expect(violations("owners", List.of(owner("PERSON", DIRECTOR, rest), owner("PERSON", COMMISSIONER, "20"))), accepted ? null : "owners");
    }

    @Test
    void threeEqualSharesAreAccepted() {
        var owners = new ArrayList<Map<String, Object>>();
        for (int i = 7; i <= 9; i++) {
            owners.add(owner("ENTITY", EntityTestData.npwp(i), "33.33"));
        }

        expect(violations("owners", owners), null);
    }

    @ParameterizedTest
    @EnumSource(LegalForm.class)
    void ownersAreListedForTheFormsThatHaveThem(LegalForm form) {
        expect(violations("legalForm", form.name(), "owners", List.of()), form.listsOwners() ? "owners" : null);
        expect(violations("legalForm", form.name()), form.listsOwners() ? null : "owners");
    }

    // R14, R15: risk level

    @ParameterizedTest
    @CsvSource({"LOW, LOW, true", "LOW, MEDIUM, true", "MEDIUM, LOW, false", "MEDIUM, MEDIUM, true", "HIGH, MEDIUM, false", "HIGH, HIGH, true"})
    void theLevelIsNotLowerThanABeneficialOwners(String owners, String entitys, boolean accepted) {
        expect(violations("people[0].beneficialOwner.riskLevel", owners, "riskLevel", entitys), accepted ? null : "riskLevel");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PEP", "FAMILY_OR_ASSOCIATE"})
    void anyPepMakesTheEntityHighRisk(String status) {
        // In management only.
        expect(violations("people[1].pepStatus", status), "riskLevel");
        expect(violations("people[1].pepStatus", status, "riskLevel", "MEDIUM"), "riskLevel");
        expect(violations("people[1].pepStatus", status, "riskLevel", "HIGH"), null);
        // A representative only.
        var representative = map("basis", "POWER_OF_ATTORNEY", "powerNumber", "1", "powerDate", "2019-01-01", "mobileNumber", "080000000002");
        expect(violations("people[1].management", null, "people[1].representative", representative, "people[1].pepStatus", status), "riskLevel");
        // A beneficial owner is then high risk too.
        expect(violations("people[0].pepStatus", status, "riskLevel", "HIGH"), "people[0].beneficialOwner.riskLevel");
        expect(violations("people[0].pepStatus", status, "riskLevel", "HIGH", "people[0].beneficialOwner.riskLevel", "HIGH"), null);
    }

    @Test
    void theStrongestPepStatusCounts() {
        assertThat(data(entity(1)).strongestPepStatus()).isEqualTo(PepStatus.NONE);
        var family = at(entity(1), "people[1].pepStatus", "FAMILY_OR_ASSOCIATE");
        assertThat(data(family).strongestPepStatus()).isEqualTo(PepStatus.FAMILY_OR_ASSOCIATE);
        assertThat(data(at(family, "people[0].pepStatus", "PEP")).strongestPepStatus()).isEqualTo(PepStatus.PEP);
    }

    @Test
    void nothingPrintsCustomerData() {
        var data = data(entity(1));
        var person = data.people().get(0);

        for (var printed : List.of(data, data.licences(), data.owners(), data.people(), person.management(), person.representative(),
                person.beneficialOwner(), new Entity("0000000001", "002", data), new EntitySubmission(data, null))) {
            assertThat(printed.toString()).doesNotContain("Uji").doesNotContain(DIRECTOR).doesNotContain(nik(7002)).doesNotContain("0210000000");
        }
    }
}
