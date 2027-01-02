package id.cbs.syariah.customer;

import static id.cbs.syariah.customer.CustomerTestData.nik;
import static id.cbs.syariah.customer.CustomerTestData.person;
import static id.cbs.syariah.customer.CustomerTestData.with;
import static id.cbs.syariah.customer.EntityTestData.COMMISSIONER;
import static id.cbs.syariah.customer.EntityTestData.DIRECTOR;
import static id.cbs.syariah.customer.EntityTestData.at;
import static id.cbs.syariah.customer.EntityTestData.body;
import static id.cbs.syariah.customer.EntityTestData.changing;
import static id.cbs.syariah.customer.EntityTestData.commissioner;
import static id.cbs.syariah.customer.EntityTestData.director;
import static id.cbs.syariah.customer.EntityTestData.entity;
import static id.cbs.syariah.customer.EntityTestData.licence;
import static id.cbs.syariah.customer.EntityTestData.npwp;
import static id.cbs.syariah.customer.EntityTestData.owner;
import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.security.StaffRole;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Issue #42: registering, changing, searching and viewing entities through the API. */
@ExtendWith(OutputCaptureExtension.class)
class EntityApiIntegrationTests extends EntityApiTest {

    @Autowired
    Customers customers;

    // R1: registering

    @Test
    void anEntityExistsOnlyOnceApproved() throws Exception {
        long id = id(registerEntity(TELLER, body(entity(1))));
        assertThat(customers("ujia")).isZero();

        act(HQ, id, "approve").andExpect(status().isOk());

        assertThat(customers("ujia")).isOne();
        assertThat(column("home_branch_code", FIRST)).isEqualTo("002");
        assertThat(column("customer_type", FIRST)).isEqualTo("ENTITY");
    }

    @ParameterizedTest
    @ValueSource(strings = {"reject", "withdraw"})
    void aRegistrationThatIsNotApprovedCreatesNothing(String action) throws Exception {
        long id = id(registerEntity(TELLER, body(entity(1))));
        act(action.equals("withdraw") ? TELLER : SUPERVISOR, id, action).andExpect(status().isOk());

        assertThat(customers("ujia")).isZero();
    }

    @Test
    void bothTypesShareOneSequenceOfNumbers() throws Exception {
        registeredEntity(entity(1));
        registered(1);
        registeredEntity(entity(2));

        assertThat(owner.fetch("select cif_number, customer_type from customer order by 1").map(r -> r.intoList()))
                .containsExactly(List.of(FIRST, "ENTITY"), List.of(SECOND, "INDIVIDUAL"), List.of("0000000003", "ENTITY"));
    }

    // R21: the record

    @Test
    void theWholeRecordComesBackAsRegistered() throws Exception {
        registeredEntity(entity(1));

        var answer = view(TELLER, FIRST).andExpect(status().isOk())
                .andExpect(jsonPath("$.customerType").value("ENTITY"))
                .andExpect(jsonPath("$.cifNumber").value(FIRST))
                .andExpect(jsonPath("$.homeBranchCode").value("002"))
                .andExpect(jsonPath("$.length()").value(4))
                .andReturn().getResponse().getContentAsString();

        Map<?, ?> entity = JsonPath.read(answer, "$.entity");
        assertThat(entity).isEqualTo(entity(1));
    }

    @Test
    void optionalDataMayBeLeftOut() throws Exception {
        var owner = "people[0].beneficialOwner.";
        var minimal = changing(entity(1), "legalForm", "CV", "amendmentNumber", null, "amendmentDate", null, "registrationNumber", null,
                "businessAddress", null, "email", null, "sourceOfFunds", "REVENUE", "sourceOfFundsOther", null, "purpose", "SAVING",
                "purposeOther", null, "licences[0].type", "NIB", "licences[0].typeOther", null, owner + "description", null,
                owner + "alias", null, owner + "currentAddress", null, owner + "employer", null, owner + "sourceOfFunds", "SALARY",
                owner + "sourceOfFundsOther", null);
        registeredEntity(minimal);

        var answer = view(TELLER, FIRST).andReturn().getResponse().getContentAsString();
        assertThat((Map<?, ?>) JsonPath.read(answer, "$.entity")).isEqualTo(minimal);
    }

    @Test
    void anEntityWithoutOwnersMayLeaveTheListOut() throws Exception {
        var koperasi = changing(entity(1), "legalForm", "KOPERASI");
        koperasi.remove("owners");
        registeredEntity(koperasi);

        view(TELLER, FIRST).andExpect(jsonPath("$.entity.owners.length()").value(0));
    }

    // R2: what a submission must carry

    @ParameterizedTest
    @ValueSource(strings = {"name", "legalForm", "npwp", "establishedIn", "establishedOn", "deedNumber", "deedDate", "licences",
            "lineOfBusiness", "activities", "address", "phone", "sourceOfFunds", "purpose", "ownersStatedOn", "people", "riskLevel", "riskReason",
            "address.city", "businessAddress.postalCode",
            "licences[0].type", "licences[0].number", "licences[0].issuedOn", "licences[0]",
            "owners[1].type", "owners[1].name", "owners[1].identityNumber", "owners[1].percentage", "owners[1]",
            "people[1].fullName", "people[1].nik", "people[1].birthDate", "people[1].pepStatus", "people[1]",
            "people[1].management.position", "people[0].representative.basis", "people[0].representative.mobileNumber",
            "people[0].beneficialOwner.basis", "people[0].beneficialOwner.riskLevel", "people[0].beneficialOwner.birthPlace",
            "people[0].beneficialOwner.gender", "people[0].beneficialOwner.maritalStatus", "people[0].beneficialOwner.address",
            "people[0].beneficialOwner.occupation", "people[0].beneficialOwner.sourceOfFunds", "people[0].beneficialOwner.yearlyIncome",
            "people[0].beneficialOwner.employer.name", "people[0].beneficialOwner.address.street"})
    void aMissingFieldIsRefusedByName(String field) throws Exception {
        registerEntity(TELLER, body(at(entity(1), field, null))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("entity." + field)))
                .andExpect(jsonPath("$.code").value("INVALID"));
        assertThat(requestCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"licences", "people"})
    void anEmptyListIsRefusedByName(String field) throws Exception {
        registerEntity(TELLER, body(at(entity(1), field, List.of()))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("entity." + field)));
    }

    /** The greatest number of items is kept, and one more is refused. */
    @ParameterizedTest
    @CsvSource({"licences, 20", "owners, 100", "people, 50"})
    void aListHasAGreatestLength(String field, int greatest) throws Exception {
        registerEntity(TELLER, body(at(entity(1), field, items(field, greatest + 1)))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("entity." + field)));

        registeredEntity(at(entity(1), field, items(field, greatest)));
        view(TELLER, FIRST).andExpect(jsonPath("$.entity." + field + ".length()").value(greatest));
    }

    /** Valid items; the first two people and owners are those of every entity. */
    private static List<Map<String, Object>> items(String field, int count) {
        return java.util.stream.IntStream.range(0, count).mapToObj(i -> switch (field) {
            case "licences" -> licence("IZIN-" + i);
            case "owners" -> i == 0 ? owner("PERSON", DIRECTOR, "50.00")
                    : owner("PERSON", "%016d".formatted(i), i < 51 ? "0.99" : "0.01");
            default -> i == 0 ? director() : at(commissioner(), "nik", "%016d".formatted(i));
        }).toList();
    }

    /** Each bad value holds RAHASIA or 98765, so that any trace of it can be found. */
    @ParameterizedTest
    @CsvSource({
        "npwp, 98765", "npwp, 00000000098765X1", "npwp, 000000000987651", "legalForm, RAHASIA", "establishedOn, RAHASIA",
        "phone, RAHASIA", "email, RAHASIA", "name, RAHASIA\u0007X", "sourceOfFunds, RAHASIA", "sourceOfFunds, SALARY", "purpose, RAHASIA",
        "address.postalCode, 98765X", "licences[0].type, RAHASIA", "licences[0].issuedOn, 98765-01-01", "licences, RAHASIA",
        "owners[0].identityNumber, 98765", "owners[0].percentage, 98765", "owners[0].percentage, 80.98765", "owners[0].percentage, 0",
        "owners[0].percentage, -98765", "owners[0].percentage, 98765e999999999", "owners[0].type, RAHASIA",
        "people[1].nik, 98765", "people[1].birthDate, RAHASIA", "people[1].pepStatus, RAHASIA", "people[1].management, RAHASIA",
        "people[0].representative.mobileNumber, RAHASIA", "people[0].representative.basis, RAHASIA",
        "people[0].representative.powerDate, RAHASIA", "people[0].beneficialOwner.basis, RAHASIA",
        "people[0].beneficialOwner.yearlyIncome, -98765", "people[0].beneficialOwner.yearlyIncome, 98765.001",
        "people[0].beneficialOwner.employer.phone, RAHASIA", "people[0].beneficialOwner.gender, RAHASIA"
    })
    void aMalformedFieldIsRefusedByNameAndItsValueAppearsNowhere(String field, String value, CapturedOutput log) throws Exception {
        registerEntity(TELLER, body(at(entity(1), field, value))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("entity." + field)))
                .andExpect(content().string(not(containsString("RAHASIA"))))
                .andExpect(content().string(not(containsString("98765"))));

        assertThat(log.getAll()).doesNotContain("RAHASIA").doesNotContain("98765");
        assertThat(requestCount()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"name, 200", "establishedIn, 100", "deedNumber, 100", "amendmentNumber, 100", "registrationNumber, 100", "lineOfBusiness, 100",
        "activities, 1000", "sourceOfFundsOther, 100", "purposeOther, 100", "riskReason, 500", "licences[0].typeOther, 100",
        "licences[0].number, 100", "owners[0].name, 200", "people[1].fullName, 200", "people[1].management.position, 100",
        "people[0].representative.powerNumber, 100", "people[0].beneficialOwner.description, 500", "people[0].beneficialOwner.alias, 200", "people[0].beneficialOwner.birthPlace, 100",
        "people[0].beneficialOwner.occupation, 100", "people[0].beneficialOwner.sourceOfFundsOther, 100"})
    void textOfTheGreatestLengthIsKeptAndLongerTextIsRefused(String field, int length) throws Exception {
        var byPower = changing(entity(1), "people[0].representative.basis", "POWER_OF_ATTORNEY",
                "people[0].representative.powerNumber", "KUASA-1", "people[0].representative.powerDate", "2019-01-01");
        registeredEntity(at(byPower, field, "a".repeat(length)));
        view(TELLER, FIRST).andExpect(jsonPath("$.entity." + field).value("a".repeat(length)));

        registerEntity(TELLER, body(at(changing(byPower, "name", "Usaha Uji 2", "npwp", npwp(2)), field, "a".repeat(length + 1)))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("entity." + field)));
    }

    @Test
    void rulesAcrossFieldsAreCheckedBeforeARequestIsMade() throws Exception {
        registerEntity(TELLER, body(at(entity(1), "people[1].birthDate", "2003-01-03"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("entity.people[1].birthDate")));
        registeredEntity(entity(1));
        changeEntity(TELLER, FIRST, body(at(entity(1), "owners[0].percentage", "70"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("entity.owners")));
        assertThat(requestCount()).isOne();
    }

    // R8: what the checker is told

    @Test
    void theCheckerSeesAnOwningEntityWithMoreThan25Percent() throws Exception {
        registerEntity(TELLER, body(at(entity(1), "owners", List.of(owner("ENTITY", npwp(8), "30"), owner("PERSON", DIRECTOR, "70")))));

        requests(SUPERVISOR).andExpect(jsonPath("$.content[0].after.entityOwnersAbove25").value(contains("Pemilik 0008")))
                .andExpect(jsonPath("$.content[0].after.people[0].fullName").value("Direktur Uji"));
    }

    // R10: one CIF per NPWP

    @Test
    void aTakenNpwpIsRefusedWhateverTheMakerSays() throws Exception {
        registeredEntity(entity(1));

        registerEntity(TELLER, body(at(entity(2), "npwp", npwp(1)), FIRST)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NPWP_TAKEN"))
                .andExpect(jsonPath("$.existing[0].cifNumber").value(FIRST));
    }

    @Test
    void anNpwpHasOnePendingRegistration() throws Exception {
        long id = id(registerEntity(TELLER, body(entity(1))));

        registerEntity(BACKOFFICE, body(at(entity(2), "npwp", npwp(1)))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PENDING_REQUEST_EXISTS"));
        // A person whose NIK has the same digits is another subject.
        register(BACKOFFICE, CustomerTestData.body(with(person(1), "nik", npwp(1)))).andExpect(status().isAccepted());

        act(SUPERVISOR, id, "reject").andExpect(status().isOk());
        registerEntity(BACKOFFICE, body(entity(1))).andExpect(status().isAccepted());
    }

    @Test
    void ofTwoChangesToOneNpwpApprovedAtOnceOneApplies() throws Exception {
        registeredEntity(entity(1));
        registeredEntity(entity(2));
        long first = id(changeEntity(TELLER, FIRST, body(at(entity(1), "npwp", npwp(9)))));
        long second = id(changeEntity(TELLER, SECOND, body(at(entity(2), "npwp", npwp(9)))));

        assertThat(approvedAtOnce(first, second)).containsExactlyInAnyOrder(200, 409);

        assertThat(owner.fetchValue("select count(*) from customer_entity where npwp = ?", npwp(9))).isEqualTo(1L);
        // The other one is unchanged, and is refused for the NPWP and nothing else.
        long refused = "PENDING".equals(requestStatus(first)) ? first : second;
        act(SUPERVISOR, refused, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NPWP_TAKEN"));
    }

    @Test
    void ofTwoPossibleDuplicatesApprovedAtOnceOneApplies() throws Exception {
        long first = id(registerEntity(TELLER, body(entity(1))));
        long second = id(registerEntity(TELLER, body(at(entity(2), "name", "Usaha Uji 1"))));

        assertThat(approvedAtOnce(first, second)).containsExactlyInAnyOrder(200, 409);

        assertThat(customers("ujia")).isOne();
    }

    @Test
    void approvingIs409WhenTheNpwpWasTakenSince() throws Exception {
        registeredEntity(entity(1));
        long id = id(registerEntity(TELLER, body(entity(2))));
        owner.execute("update customer_entity set npwp = ? where tenant_id = 'ujia'", npwp(2));

        act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NPWP_TAKEN"));
        assertThat(requestStatus(id)).isEqualTo("PENDING");
    }

    // R11: possible duplicates

    @ParameterizedTest
    @CsvSource({
        "'usaha  UJI-1.', IZIN-2, true", // same name
        "Lain, izin 1, true", // same licence number
        "Usaha Uji 11, IZIN-11, false"
    })
    void sameEntitiesAreRecognisedByNameOrLicence(String name, String licence, boolean possible) throws Exception {
        registeredEntity(entity(1));

        var answer = registerEntity(TELLER, body(changing(entity(2), "name", name, "licences[0].number", licence)));

        if (possible) {
            answer.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("POSSIBLE_DUPLICATE"))
                    .andExpect(jsonPath("$.existing[*].cifNumber").value(contains(FIRST)));
        } else {
            answer.andExpect(status().isAccepted());
        }
    }

    @Test
    void anIndividualIsNoDuplicateOfAnEntity() throws Exception {
        registered(with(person(1), "fullName", "Usaha Uji 1"));

        registerEntity(TELLER, body(entity(1))).andExpect(status().isAccepted());
    }

    @Test
    void theMakerMayNameThemAsOtherEntitiesAndTheCheckerSeesThat() throws Exception {
        registeredEntity(entity(1));
        var same = at(entity(2), "name", "Usaha Uji 1");
        registerEntity(TELLER, body(same, SECOND)).andExpect(status().isConflict());

        long id = id(registerEntity(TELLER, body(same, FIRST)));

        requests(SUPERVISOR).andExpect(jsonPath("$.content[?(@.id == " + id + ")].after.differentFrom[0]").value(contains(FIRST)));
        act(SUPERVISOR, id, "approve").andExpect(status().isOk());
    }

    @Test
    void approvingIs409WhenAPossibleDuplicateAppearedSince() throws Exception {
        long id = id(registerEntity(TELLER, body(entity(1))));
        registeredEntity(entity(2));
        owner.execute("update customer set full_name = 'USAHA UJI 1' where tenant_id = 'ujia'");

        act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("POSSIBLE_DUPLICATE"));
    }

    @Test
    void approvingIs409WhenAnotherPossibleDuplicateAppearedThanTheOneNamed() throws Exception {
        registeredEntity(entity(1));
        long id = id(registerEntity(TELLER, body(changing(entity(3), "name", "Usaha Uji 1"), FIRST)));
        registeredEntity(at(entity(2), "licences[0].number", "IZIN-3"));

        act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("POSSIBLE_DUPLICATE"));
        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertThat(customers("ujia")).isEqualTo(2);
    }

    @Test
    void approvingAChangeIs409WhenAPossibleDuplicateAppearedSince() throws Exception {
        registeredEntity(entity(1));
        long id = id(changeEntity(TELLER, FIRST, body(at(entity(1), "name", "Usaha Uji 2"))));
        registeredEntity(entity(2));

        act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("POSSIBLE_DUPLICATE"));
        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertThat(column("full_name", FIRST)).isEqualTo("Usaha Uji 1");
    }

    // R17: changing

    @Test
    void aChangeAppliesOnlyOnceApproved() throws Exception {
        registeredEntity(entity(1));
        registeredEntity(entity(2));
        var changed = changing(entity(1), "legalForm", "CV", "phone", "0210000009", "licences", List.of(licence("B"), licence("A")),
                "owners", List.of(owner("PERSON", DIRECTOR, "100.00")), "people", List.of(director()));
        long id = id(changeEntity(TELLER, FIRST, body(changed)));
        view(TELLER, FIRST).andExpect(jsonPath("$.entity.legalForm").value("PT")).andExpect(jsonPath("$.entity.people.length()").value(2));

        act(SUPERVISOR, id, "approve").andExpect(status().isOk());

        var answer = view(TELLER, FIRST).andReturn().getResponse().getContentAsString();
        assertThat((Map<?, ?>) JsonPath.read(answer, "$.entity")).isEqualTo(changed);
        // Another entity keeps all it had.
        var other = view(TELLER, SECOND).andReturn().getResponse().getContentAsString();
        assertThat((Map<?, ?>) JsonPath.read(other, "$.entity")).isEqualTo(entity(2));
        // R19: the person who is gone stays in the audit log.
        assertThat(owner.fetchSingle("select before->'people'->1->>'nik', after->'people'->1, username, approval_request_id from audit_record"
                + " where action = 'CUSTOMER_UPDATED'").intoList()).containsExactly(COMMISSIONER, null, "ujia.spv1", id);
    }

    @Test
    void anEntityHasOnePendingChange() throws Exception {
        registeredEntity(entity(1));
        changeEntity(TELLER, FIRST, body(at(entity(1), "phone", "0210000001"))).andExpect(status().isAccepted());

        changeEntity(BACKOFFICE, FIRST, body(at(entity(1), "phone", "0210000002"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PENDING_REQUEST_EXISTS"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"update customer set mobile_number = '0219999999'", "update customer_entity set activities = 'Lain'",
            "update customer_entity_person set full_name = 'Lain' where sequence = 2", "delete from customer_entity_licence"})
    void approvingIs409WhenTheEntityChangedSince(String change) throws Exception {
        registeredEntity(entity(1));
        long id = id(changeEntity(TELLER, FIRST, body(at(entity(1), "phone", "0210000001"))));
        owner.execute(change);

        act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RECORD_CHANGED"));
        assertThat(requestStatus(id)).isEqualTo("PENDING");
    }

    @Test
    void approvingIs409WhenTheDataIsNotValidAnyMore() throws Exception {
        registeredEntity(entity(1));
        long change = id(changeEntity(TELLER, FIRST, body(at(entity(1), "ownersStatedOn", "2020-01-02"))));
        long registration = id(registerEntity(TELLER, body(at(entity(2), "ownersStatedOn", "2020-01-02"))));
        // Arranged as a new row: the database refuses to move a date back (issue #21).
        owner.execute("delete from business_date where tenant_id = 'ujia'");
        owner.execute("insert into business_date (tenant_id, business_date) values ('ujia', date '2020-01-01')");

        for (long id : List.of(registration, change)) {
            act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_LONGER_VALID"));
            assertThat(requestStatus(id)).isEqualTo("PENDING");
        }
    }

    @ParameterizedTest
    @CsvSource({"name, Usaha Uji 1", "licences[0].number, IZIN-1"})
    void aChangeOfNameOrLicenceLooksForPossibleDuplicates(String field, String value) throws Exception {
        registeredEntity(entity(1));
        registeredEntity(entity(2));

        changeEntity(TELLER, SECOND, body(at(entity(2), field, value))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.existing[*].cifNumber").value(contains(FIRST)));
        changeEntity(TELLER, SECOND, body(at(entity(2), "npwp", npwp(1)))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NPWP_TAKEN"));
        // Its own name and licence are no duplicate of itself.
        changeEntity(TELLER, SECOND, body(at(entity(2), "name", "usaha uji 2"))).andExpect(status().isAccepted());
    }

    @Test
    void knownPossibleDuplicatesAreNotRaisedAgainWhenTheIdentityStays() throws Exception {
        registeredEntity(entity(1));
        var same = at(entity(2), "name", "Usaha Uji 1");
        act(HQ, id(registerEntity(TELLER, body(same, FIRST))), "approve").andExpect(status().isOk());

        act(SUPERVISOR, id(changeEntity(TELLER, SECOND, body(at(same, "phone", "0210000001")))), "approve").andExpect(status().isOk());
    }

    // R14: risk levels

    @Test
    void aNewReasonOrPepStatusAloneIsANewEntry() throws Exception {
        var high = at(entity(1), "riskLevel", "HIGH");
        registeredEntity(high);
        high = at(high, "riskReason", "Alasan baru");
        changedEntity(FIRST, high);
        view(TELLER, FIRST).andExpect(jsonPath("$.entity.riskReason").value("Alasan baru"));
        changedEntity(FIRST, at(high, "people[1].pepStatus", "FAMILY_OR_ASSOCIATE"));

        assertThat(owner.fetch("select sequence, level, reason, pep_status from customer_risk_level order by sequence")
                .map(r -> r.intoList())).containsExactly(List.of(1, "HIGH", "Usaha lama", "NONE"),
                        List.of(2, "HIGH", "Alasan baru", "NONE"), List.of(3, "HIGH", "Alasan baru", "FAMILY_OR_ASSOCIATE"));
    }

    @Test
    void everyRiskLevelIsKept() throws Exception {
        long first = registeredEntity(entity(1));
        changedEntity(FIRST, at(entity(1), "phone", "0210000001"));
        long second = changedEntity(FIRST, changing(entity(1), "people[1].pepStatus", "PEP", "riskLevel", "HIGH", "riskReason", "Komisaris PEP"));

        assertThat(owner.fetch("select sequence, level, reason, pep_status, maker, checker, approval_request_id from customer_risk_level"
                + " order by sequence").map(r -> r.intoList())).containsExactly(
                        List.of(1, "LOW", "Usaha lama", "NONE", "ujia.teller1", "ujia.hq1", first),
                        List.of(2, "HIGH", "Komisaris PEP", "PEP", "ujia.teller1", "ujia.hq1", second));
        view(TELLER, FIRST).andExpect(jsonPath("$.entity.riskLevel").value("HIGH"));
    }

    // R20: searching

    @Test
    void entitiesAreFoundByNumberNpwpOrName() throws Exception {
        registeredEntity(entity(1));
        registeredEntity(at(entity(2), "name", "Koperasi Kedua"));

        for (Map<String, Object> criteria : List.<Map<String, Object>>of(Map.of("cifNumber", SECOND), Map.of("npwp", npwp(2)),
                Map.of("name", "kopER"), Map.of("npwp", npwp(2), "name", "koperasi"))) {
            search(TELLER, criteria).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].cifNumber").value(SECOND))
                    .andExpect(jsonPath("$.content[0].customerType").value("ENTITY"))
                    .andExpect(jsonPath("$.content[0].fullName").value("Koperasi Kedua"))
                    .andExpect(jsonPath("$.content[0].legalForm").value("PT"))
                    .andExpect(jsonPath("$.content[0].npwp").value("************0002"))
                    .andExpect(jsonPath("$.content[0].riskLevel").value("LOW"))
                    .andExpect(content().string(not(containsString("Direktur"))));
        }
        for (Map<String, Object> criteria : List.<Map<String, Object>>of(Map.of("npwp", npwp(9)), Map.of("nik", DIRECTOR), Map.of("nik", npwp(1)),
                Map.of("name", "usaha", "birthDate", "1985-03-02"), Map.of("npwp", npwp(1), "name", "koperasi"))) {
            search(TELLER, criteria).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
        search(TELLER, Map.of("npwp", "123")).andExpect(status().isBadRequest());
    }

    @Test
    void aNameFindsBothTypesInPages() throws Exception {
        registeredEntity(at(entity(1), "name", "Nasabah Uji"));
        registered(1);
        registered(2);

        search(TELLER, Map.of("name", "nasabah"), "size", "2").andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[*].customerType").value(contains("ENTITY", "INDIVIDUAL")))
                .andExpect(jsonPath("$.content[1].legalForm").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.content[1].npwp").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.content[1].nik").value("************0001"));
        search(TELLER, Map.of("name", "nasabah"), "size", "2", "page", "1").andExpect(jsonPath("$.content[*].cifNumber").value(contains("0000000003")));
        // An NPWP finds no individual.
        search(TELLER, Map.of("npwp", nik(1))).andExpect(jsonPath("$.totalElements").value(0));
    }

    // R23: audit

    @Test
    void everyActionIsAudited() throws Exception {
        long id = registeredEntity(entity(1));
        search(TELLER, Map.of("npwp", npwp(1))).andExpect(status().isOk());
        view(SUPERVISOR, FIRST).andExpect(status().isOk());

        assertThat(owner.fetch("select action, subject_id, username, approval_request_id from audit_record where subject_type = 'CUSTOMER'"
                + " order by id").map(r -> java.util.Arrays.asList(r.get(0), r.get(1), r.get(2), r.get(3)))).containsExactly(
                        java.util.Arrays.asList("CUSTOMER_CREATED", FIRST, "ujia.hq1", id),
                        java.util.Arrays.asList("CUSTOMER_SEARCHED", null, "ujia.teller1", null),
                        java.util.Arrays.asList("CUSTOMER_VIEWED", FIRST, "ujia.spv1", null));
        assertThat(owner.fetchSingle("select after->>'name', after->>'npwp', after->'people'->0->>'nik', after->>'homeBranchCode', before::text"
                + " from audit_record where action = 'CUSTOMER_CREATED'").intoList())
                .containsExactly("Usaha Uji 1", npwp(1), DIRECTOR, "002", null);
        assertThat(owner.fetchSingle("select after->>'npwp', after->>'shown' from audit_record where action = 'CUSTOMER_SEARCHED'").intoList())
                .containsExactly("************0001", "[\"" + FIRST + "\"]");
    }

    // R24: other modules

    @Test
    void otherModulesLearnTheTypeAndNobodysName() throws Exception {
        registeredEntity(entity(1));
        var teller = staff("ujia", "ujia.teller9", "001", StaffRole.TELLER);

        assertThat(callAs(teller, () -> customers.find(FIRST)))
                .contains(new CustomerSummary(FIRST, CustomerType.ENTITY, "Usaha Uji 1", "002", RiskLevel.LOW));
    }
}
