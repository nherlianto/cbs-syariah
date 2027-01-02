package id.cbs.syariah.customer;

import static id.cbs.syariah.customer.CustomerTestData.address;
import static id.cbs.syariah.customer.CustomerTestData.body;
import static id.cbs.syariah.customer.CustomerTestData.nik;
import static id.cbs.syariah.customer.CustomerTestData.person;
import static id.cbs.syariah.customer.CustomerTestData.with;
import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.security.StaffRole;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;

/** Issue #35: registering, changing, searching and viewing customers through the API. */
@ExtendWith(OutputCaptureExtension.class)
class CustomerApiIntegrationTests extends CustomerApiTest {

    @Autowired
    Customers customers;

    // R1, R2: registering

    @Test
    void aCustomerExistsOnlyOnceApproved() throws Exception {
        long id = id(register(TELLER, body(person(1))));
        assertThat(customers("ujia")).isZero();

        // HQ of branch 001 approves; the home branch is still the maker's.
        act(HQ, id, "approve").andExpect(status().isOk());

        assertThat(customers("ujia")).isOne();
        assertThat(column("home_branch_code", FIRST)).isEqualTo("002");
    }

    @ParameterizedTest
    @ValueSource(strings = {"reject", "withdraw"})
    void aRegistrationThatIsNotApprovedCreatesNothing(String action) throws Exception {
        long id = id(register(TELLER, body(person(1))));
        act(action.equals("withdraw") ? TELLER : SUPERVISOR, id, action).andExpect(status().isOk());

        assertThat(customers("ujia")).isZero();
    }

    @Test
    void numbersFollowEachOtherAndARefusedApprovalUsesNone() throws Exception {
        long second = id(register(TELLER, body(person(2))));
        // Another registration takes the first number, and the NIK that the next one asks for.
        registered(1);
        long taken = id(register(TELLER, body(person(3))));
        owner.execute("update customer set nik = ? where tenant_id = 'ujia'", nik(3));
        act(SUPERVISOR, taken, "approve").andExpect(status().isConflict());

        act(SUPERVISOR, second, "approve").andExpect(status().isOk());

        assertThat(owner.fetch("select cif_number from customer order by 1").getValues(0, String.class)).containsExactly(FIRST, SECOND);
    }

    @Test
    void theWholeRecordComesBackAsRegistered() throws Exception {
        registered(1);

        var answer = view(TELLER, FIRST).andExpect(status().isOk())
                .andExpect(jsonPath("$.cifNumber").value(FIRST))
                .andExpect(jsonPath("$.homeBranchCode").value("002"))
                .andReturn().getResponse().getContentAsString();

        Map<?, ?> customer = com.jayway.jsonpath.JsonPath.read(answer, "$.customer");
        assertThat(customer).isEqualTo(with(person(1), "netWorth", "250000000.00"));
    }

    @Test
    void optionalDataMayBeLeftOut() throws Exception {
        var person = person(1);
        List.of("alias", "currentAddress", "email", "employer", "netWorth", "sourceOfFundsOther", "purposeOther").forEach(person::remove);
        registered(with(person, "sourceOfFunds", "SALARY", "purpose", "SAVING"));

        view(TELLER, FIRST).andExpect(status().isOk())
                .andExpect(jsonPath("$.customer.employer").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.customer.netWorth").value(org.hamcrest.Matchers.nullValue()));
    }

    // R3, R4: what a submission must carry

    @ParameterizedTest
    @ValueSource(strings = {"nik", "fullName", "birthDate", "birthPlace", "gender", "maritalStatus", "nationality", "motherMaidenName",
            "address", "mobileNumber", "occupation", "sourceOfFunds", "yearlyIncome", "purpose", "actsForSelf", "pepStatus",
            "riskLevel", "riskReason"})
    void aMissingFieldIsRefusedByName(String field) throws Exception {
        var person = person(1);
        person.remove(field);

        register(TELLER, body(person)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("customer." + field)))
                .andExpect(jsonPath("$.code").value("INVALID"));
        assertThat(requestCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"street", "kelurahan", "kecamatan", "city", "province", "postalCode"})
    void aMissingPartOfAnAddressIsRefusedByName(String field) throws Exception {
        for (var which : List.of("address", "currentAddress")) {
            var address = address("Jalan Uji 1");
            address.put(field, "  ");
            register(TELLER, body(with(person(1), which, address))).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors").value(hasKey("customer." + which + "." + field)));
        }
    }

    /** Each bad value holds RAHASIA or 98765, so that any trace of it can be found. */
    @ParameterizedTest
    @CsvSource({
        "nik, 98765", "nik, 00010102038598765X", "mobileNumber, 98765", "email, RAHASIA", "birthDate, RAHASIA",
        "birthDate, 98765-01-01", "gender, RAHASIA", "maritalStatus, RAHASIA", "yearlyIncome, RAHASIA", "yearlyIncome, -98765",
        "yearlyIncome, 98765.001", "netWorth, 987650000000000000000", "yearlyIncome, 98765e999999999", "nationality, RAHASIA",
        "actsForSelf, RAHASIA", "riskLevel, RAHASIA", "fullName, RAHASIA\u0007X", "employer, RAHASIA",
        "sourceOfFunds, RAHASIA", "purpose, RAHASIA", "pepStatus, RAHASIA", "address.postalCode, 98765X",
        "currentAddress.postalCode, 987654", "employer.phone, RAHASIA"
    })
    void aMalformedFieldIsRefusedByNameAndItsValueAppearsNowhere(String field, String value, CapturedOutput log) throws Exception {
        register(TELLER, body(withPath(field, value))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("customer." + field)))
                .andExpect(content().string(not(containsString("RAHASIA"))))
                .andExpect(content().string(not(containsString("98765"))));

        assertThat(log.getAll()).doesNotContain("RAHASIA").doesNotContain("98765");
        assertThat(requestCount()).isZero();
    }

    /** Person 1, with one field changed, which may be one of an address or the employer. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> withPath(String path, Object value) {
        var person = person(1);
        var parts = path.split("\\.");
        var holder = parts.length == 1 ? person : (Map<String, Object>) person.get(parts[0]);
        holder.put(parts[parts.length - 1], value);
        return person;
    }

    static Stream<Arguments> valuesOfAnotherType() {
        return Stream.of(arguments("riskLevel", 0), arguments("riskLevel", "0"), arguments("pepStatus", 0), arguments("gender", 1),
                arguments("maritalStatus", 0), arguments("sourceOfFunds", 0), arguments("purpose", 0), arguments("birthDate", 5000),
                arguments("birthDate", "1985-03-02T10:00:00Z"), arguments("birthDate", List.of(1985, 3, 2)),
                arguments("actsForSelf", 1), arguments("actsForSelf", "true"));
    }

    /** A number is never read as the constant, date or confirmation it happens to stand for. */
    @ParameterizedTest
    @MethodSource("valuesOfAnotherType")
    void aValueOfAnotherTypeIsNotConverted(String field, Object value) throws Exception {
        register(TELLER, body(with(person(1), field, value))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("customer." + field)));
        assertThat(requestCount()).isZero();
    }

    static final Map<String, Integer> LONGEST = Map.ofEntries(entry("fullName", 200), entry("alias", 200), entry("birthPlace", 100),
            entry("motherMaidenName", 200), entry("occupation", 100), entry("sourceOfFundsOther", 100), entry("purposeOther", 100),
            entry("riskReason", 500), entry("address.street", 200), entry("address.kelurahan", 100), entry("address.kecamatan", 100),
            entry("address.city", 100), entry("address.province", 100), entry("currentAddress.street", 200),
            entry("currentAddress.province", 100), entry("employer.name", 200), entry("employer.address", 300));

    @Test
    void textOfTheGreatestLengthIsKeptAndLongerTextIsRefusedByName() throws Exception {
        for (var field : LONGEST.entrySet()) {
            register(TELLER, body(withPath(field.getKey(), "x".repeat(field.getValue() + 1)))).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors").value(hasKey("customer." + field.getKey())));
        }
        register(TELLER, body(withPath("email", "a@" + "contoh.".repeat(36) + "test"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("customer.email")));

        for (var field : LONGEST.entrySet()) {
            cleanUp();
            setUp();
            registered(withPath(field.getKey(), "x".repeat(field.getValue())));
            view(TELLER, FIRST).andExpect(jsonPath("$.customer." + field.getKey()).value("x".repeat(field.getValue())));
        }
    }

    @Test
    void anEmployerNeedsAName() throws Exception {
        register(TELLER, body(with(person(1), "employer", Map.of("phone", "0210000000")))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("customer.employer.name")));
    }

    @Test
    void namingOtherPeopleIsOptionalButMustBeByCifNumber() throws Exception {
        register(TELLER, body(person(1), FIRST, "RAHASIA")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("differentFrom[1]")))
                .andExpect(content().string(not(containsString("RAHASIA"))));

        register(TELLER, CustomerTestData.JSON.writeValueAsString(Map.of("customer", person(1)))).andExpect(status().isAccepted());
        register(TELLER, body(person(2)).replace("\"differentFrom\":[]", "\"differentFrom\":null")).andExpect(status().isAccepted());
    }

    @Test
    void aBodyThatIsNotJsonIsRefusedWithoutRepeatingIt(CapturedOutput log) throws Exception {
        for (var body : List.of("RAHASIA", "", "null", "{\"customer\": null}")) {
            register(TELLER, body).andExpect(status().isBadRequest()).andExpect(content().string(not(containsString("RAHASIA"))));
        }
        assertThat(log.getAll()).doesNotContain("RAHASIA");
    }

    @Test
    void rulesAcrossFieldsAreCheckedBeforeARequestIsMade() throws Exception {
        register(TELLER, body(with(person(1), "birthDate", "2003-01-03", "actsForSelf", false, "pepStatus", "PEP")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("customer.birthDate")))
                .andExpect(jsonPath("$.errors").value(hasKey("customer.actsForSelf")))
                .andExpect(jsonPath("$.errors").value(hasKey("customer.riskLevel")));
        assertThat(requestCount()).isZero();
    }

    // R5, R6: one CIF per NIK

    @Test
    void aTakenNikIsRefusedWhateverTheMakerSays() throws Exception {
        registered(1);

        register(TELLER, body(with(person(2), "nik", nik(1)), FIRST)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("NIK_TAKEN")).andExpect(jsonPath("$.code").value("NIK_TAKEN"))
                .andExpect(jsonPath("$.existing[0].cifNumber").value(FIRST));
    }

    @Test
    void aNikHasOnePendingRegistration() throws Exception {
        long id = id(register(TELLER, body(person(1))));

        register(BACKOFFICE, body(person(1))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PENDING_REQUEST_EXISTS"));

        act(SUPERVISOR, id, "reject").andExpect(status().isOk());
        register(BACKOFFICE, body(person(1))).andExpect(status().isAccepted());
    }

    @Test
    void ofTwoChangesToOneNikApprovedAtOnceOneApplies() throws Exception {
        registered(1);
        registered(2);
        long first = id(change(TELLER, FIRST, body(with(person(1), "nik", nik(9)))));
        long second = id(change(TELLER, SECOND, body(with(person(2), "nik", nik(9)))));

        assertThat(approvedAtOnce(first, second)).containsExactlyInAnyOrder(200, 409);

        assertThat(owner.fetchValue("select count(*) from customer where nik = ?", nik(9))).isEqualTo(1L);
    }

    @Test
    void ofTwoPossibleDuplicatesApprovedAtOnceOneApplies() throws Exception {
        long first = id(register(TELLER, body(person(1))));
        long second = id(register(TELLER, body(with(person(1), "nik", nik(2)))));

        assertThat(approvedAtOnce(first, second)).containsExactlyInAnyOrder(200, 409);

        assertThat(customers("ujia")).isOne();
    }

    /**
     * The answers to approving both, where neither may pass the tenant's counter row until both have
     * reached it. Without the lock there, both would already have checked for duplicates by then.
     */
    List<Integer> approvedAtOnce(long first, long second) throws Exception {
        owner.execute("insert into customer_counter (tenant_id, last_number) values ('ujia', 0) on conflict do nothing");
        var executor = Executors.newFixedThreadPool(2);
        try {
            var answers = owner.transactionResult(t -> {
                t.dsl().execute("select * from customer_counter where tenant_id = 'ujia' for update");
                var approvals = List.of(first, second).stream().map(id -> executor.submit(
                        () -> act(SUPERVISOR, id, "approve").andReturn().getResponse().getStatus())).toList();
                awaitLockWaits(2);
                return approvals;
            });
            return List.of(answers.get(0).get(30, TimeUnit.SECONDS), answers.get(1).get(30, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    void awaitLockWaits(int waiting) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            if ((Long) owner.fetchValue("select count(*) from pg_stat_activity where wait_event_type = 'Lock'") == waiting) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("not " + waiting + " waiting for a lock");
    }

    /** The unique key catches what slips past the check, and the number that the approval took is used again. */
    @Test
    void aNikTakenDuringTheApprovalIsRefusedAndLeavesNoGapInTheNumbers() throws Exception {
        registered(1);
        long id = id(register(TELLER, body(person(2))));
        var executor = Executors.newSingleThreadExecutor();
        try {
            var answer = owner.transactionResult(t -> {
                t.dsl().execute("update customer set nik = ? where tenant_id = 'ujia'", nik(2));
                var approval = executor.submit(() -> act(SUPERVISOR, id, "approve").andReturn().getResponse().getStatus());
                awaitLockWaits(1);
                return approval;
            });
            assertThat(answer.get(30, TimeUnit.SECONDS)).isEqualTo(409);
        } finally {
            executor.shutdownNow();
        }
        assertThat(requestStatus(id)).isEqualTo("PENDING");

        registered(3);
        view(TELLER, SECOND).andExpect(jsonPath("$.customer.nik").value(nik(3)));
    }

    // R7: possible duplicates

    @ParameterizedTest
    @CsvSource({
        "nasabah  UJI 1, Ibu Lain, true", // same name
        "Orang Lain, ibu uji 1, true", // same mother's maiden name
        "Orang Lain, Ibu Lain, false"
    })
    void samePeopleAreRecognisedByBirthDateAndNameOrMother(String name, String mother, boolean possible) throws Exception {
        registered(1);
        var person = with(person(2), "fullName", name, "motherMaidenName", mother);

        var answer = register(TELLER, body(person));

        if (possible) {
            answer.andExpect(status().isConflict())
                    .andExpect(jsonPath("$.reason").value("POSSIBLE_DUPLICATE"))
                    .andExpect(jsonPath("$.existing[*].cifNumber").value(contains(FIRST)));
        } else {
            answer.andExpect(status().isAccepted());
        }
        register(TELLER, body(with(person, "nik", nik(3), "birthDate", "1985-03-03"))).andExpect(status().isAccepted());
    }

    @Test
    void theMakerMayNameThemAsOtherPeopleAndTheCheckerSeesThat() throws Exception {
        registered(1);
        var twin = with(person(2), "motherMaidenName", "Ibu Uji 1");

        long id = id(register(TELLER, body(twin, FIRST)));

        requests(SUPERVISOR).andExpect(jsonPath("$.content[0].after.differentFrom").value(contains(FIRST)));
        act(SUPERVISOR, id, "approve").andExpect(status().isOk());
        assertThat(customers("ujia")).isEqualTo(2);
    }

    @Test
    void theMakerMustNameExactlyThoseFoundNow() throws Exception {
        registered(1);
        var twin = with(person(2), "motherMaidenName", "Ibu Uji 1");
        long id = id(register(TELLER, body(twin, FIRST)));
        act(SUPERVISOR, id, "approve").andExpect(status().isOk());
        var triplet = with(person(3), "motherMaidenName", "Ibu Uji 1");

        for (var named : List.of(new String[] {FIRST}, new String[] {FIRST, SECOND, "0000000009"})) {
            register(TELLER, body(triplet, named)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("POSSIBLE_DUPLICATE"))
                    .andExpect(jsonPath("$.existing[*].cifNumber").value(contains(FIRST, SECOND)));
        }
        register(TELLER, body(triplet, SECOND, FIRST)).andExpect(status().isAccepted());
        register(TELLER, body(person(4), FIRST)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").value(hasKey("differentFrom")));
    }

    @Test
    void theCheckerSeesWhenTheNikDoesNotFit() throws Exception {
        register(TELLER, body(with(person(1), "gender", "FEMALE"))).andExpect(status().isAccepted());
        register(TELLER, body(person(2))).andExpect(status().isAccepted());

        requests(SUPERVISOR).andExpect(jsonPath("$.content[*].after.nikFitsBirthDateAndGender").value(contains(true, false)));
    }

    // R9, R10, R11: changing

    @Test
    void aChangeAppliesOnlyOnceApproved() throws Exception {
        registered(1);
        var changed = with(person(1), "fullName", "Nama Baru", "employer", null, "yearlyIncome", 1);

        long id = id(change(TELLER, FIRST, body(changed)));

        assertThat(column("full_name", FIRST)).isEqualTo("Nasabah Uji 1");
        requests(SUPERVISOR)
                .andExpect(jsonPath("$.content[0].kind").value("CUSTOMER_UPDATE"))
                .andExpect(jsonPath("$.content[0].subjectId").value(FIRST))
                .andExpect(jsonPath("$.content[0].before.fullName").value("Nasabah Uji 1"))
                .andExpect(jsonPath("$.content[0].after.fullName").value("Nama Baru"));

        act(SUPERVISOR, id, "approve").andExpect(status().isOk());
        view(TELLER, FIRST)
                .andExpect(jsonPath("$.cifNumber").value(FIRST))
                .andExpect(jsonPath("$.homeBranchCode").value("002"))
                .andExpect(jsonPath("$.customer.fullName").value("Nama Baru"))
                .andExpect(jsonPath("$.customer.employer").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.customer.yearlyIncome").value("1.00"));
    }

    @Test
    void aCustomerHasOnePendingChange() throws Exception {
        registered(1);
        change(TELLER, FIRST, body(with(person(1), "occupation", "Guru"))).andExpect(status().isAccepted());

        change(BACKOFFICE, FIRST, body(with(person(1), "occupation", "Petani"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PENDING_REQUEST_EXISTS"));
    }

    @Test
    void aChangeIsCheckedLikeARegistration() throws Exception {
        registered(1);
        registered(2);

        change(TELLER, SECOND, body(with(person(2), "nik", nik(1)))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("NIK_TAKEN"));
        change(TELLER, SECOND, body(with(person(2), "fullName", "Nasabah Uji 1"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("POSSIBLE_DUPLICATE"));
        change(TELLER, SECOND, body(with(person(2), "actsForSelf", false))).andExpect(status().isBadRequest());
        change(TELLER, SECOND, body(with(person(2), "fullName", "Nasabah Uji 1"), FIRST)).andExpect(status().isAccepted());
    }

    @ParameterizedTest
    @CsvSource({"fullName, Nasabah Uji 1", "motherMaidenName, Ibu Uji 1", "birthDate, 1985-03-02"})
    void aChangeOfAnyIdentityFieldLooksForPossibleDuplicates(String field, String value) throws Exception {
        registered(1);
        // The same mother as customer 1, but not the same birth date; or the same birth date and nothing else.
        var second = field.equals("birthDate") ? with(person(2), "birthDate", "1985-03-04", "motherMaidenName", "Ibu Uji 1") : person(2);
        registered(second);

        change(TELLER, SECOND, body(with(second, field, value))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("POSSIBLE_DUPLICATE"))
                .andExpect(jsonPath("$.existing[*].cifNumber").value(contains(FIRST)));
    }

    @Test
    void knownPossibleDuplicatesAreNotRaisedAgainWhenTheIdentityStays() throws Exception {
        registered(1);
        var twin = with(person(2), "motherMaidenName", "Ibu Uji 1");
        act(SUPERVISOR, id(register(TELLER, body(twin, FIRST))), "approve").andExpect(status().isOk());

        long id = id(change(TELLER, SECOND, body(with(twin, "occupation", "Guru"))));
        act(SUPERVISOR, id, "approve").andExpect(status().isOk());
    }

    @Test
    void approvingIs409WhenTheCustomerChangedSince() throws Exception {
        registered(1);
        long id = id(change(TELLER, FIRST, body(with(person(1), "occupation", "Guru"))));
        owner.execute("update customer set mobile_number = '080000000009' where tenant_id = 'ujia'");

        act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RECORD_CHANGED"));

        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertThat(column("occupation", FIRST)).isEqualTo("Pedagang");
    }

    @Test
    void approvingIs409WhenTheNikWasTakenSince() throws Exception {
        registered(1);
        long id = id(register(TELLER, body(person(2))));
        owner.execute("update customer set nik = ? where tenant_id = 'ujia'", nik(2));

        act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NIK_TAKEN"))
                .andExpect(content().string(not(containsString(nik(2)))));

        assertThat(requestStatus(id)).isEqualTo("PENDING");
    }

    @Test
    void approvingIs409WhenAPossibleDuplicateAppearedSince() throws Exception {
        long id = id(register(TELLER, body(with(person(2), "motherMaidenName", "Ibu Uji 1"))));
        registered(1);

        act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("POSSIBLE_DUPLICATE"));

        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertThat(customers("ujia")).isOne();
    }

    @Test
    void approvingAChangeIs409WhenAPossibleDuplicateAppearedSince() throws Exception {
        registered(1);
        long id = id(change(TELLER, FIRST, body(with(person(1), "fullName", "Nasabah Uji 2"))));
        registered(2);

        act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("POSSIBLE_DUPLICATE"));

        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertThat(column("full_name", FIRST)).isEqualTo("Nasabah Uji 1");
    }

    @Test
    void approvingIs409WhenAnotherPossibleDuplicateAppearedThanTheOneNamed() throws Exception {
        registered(1);
        long id = id(register(TELLER, body(with(person(3), "motherMaidenName", "Ibu Uji 1"), FIRST)));
        registered(with(person(2), "fullName", "Nasabah Uji 3"));

        act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("POSSIBLE_DUPLICATE"));

        assertThat(requestStatus(id)).isEqualTo("PENDING");
        assertThat(customers("ujia")).isEqualTo(2);
    }

    /** The data is valid when it is asked for, and not when it is approved: here because the customer is not 17 then. */
    @Test
    void approvingIs409WhenTheDataIsNotValidAnyMore() throws Exception {
        registered(1);
        long registration = id(register(TELLER, body(with(person(2), "birthDate", "2003-01-02"))));
        long change = id(change(TELLER, FIRST, body(with(person(1), "birthDate", "2003-01-02"))));
        owner.execute("update business_date set business_date = '2020-01-01' where tenant_id = 'ujia'");

        for (long id : List.of(registration, change)) {
            act(SUPERVISOR, id, "approve").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_LONGER_VALID"));
            assertThat(requestStatus(id)).isEqualTo("PENDING");
        }
    }

    // R13: risk levels

    @Test
    void aNewReasonOrPepStatusAloneIsANewEntry() throws Exception {
        var person = with(person(1), "riskLevel", "HIGH");
        registered(person);
        person.put("riskReason", "Alasan baru");
        act(HQ, id(change(TELLER, FIRST, body(person))), "approve").andExpect(status().isOk());
        view(TELLER, FIRST).andExpect(jsonPath("$.customer.riskReason").value("Alasan baru"));
        person.put("pepStatus", "PEP");
        act(HQ, id(change(TELLER, FIRST, body(person))), "approve").andExpect(status().isOk());

        assertThat(owner.fetch("select sequence, level, reason, pep_status from customer_risk_level order by sequence")
                .map(r -> r.intoList())).containsExactly(List.of(1, "HIGH", "Usaha kecil di pasar", "NONE"),
                        List.of(2, "HIGH", "Alasan baru", "NONE"), List.of(3, "HIGH", "Alasan baru", "PEP"));
    }

    @Test
    void everyRiskLevelIsKept() throws Exception {
        long first = registered(1);
        long second = id(change(TELLER, FIRST, body(with(person(1), "riskLevel", "HIGH", "riskReason", "Keluarga pejabat",
                "pepStatus", "FAMILY_OR_ASSOCIATE"))));
        act(HQ, second, "approve").andExpect(status().isOk());
        // A change of something else adds no level.
        var high = with(person(1), "riskLevel", "HIGH", "riskReason", "Keluarga pejabat", "pepStatus", "FAMILY_OR_ASSOCIATE");
        act(HQ, id(change(BACKOFFICE, FIRST, body(with(high, "occupation", "Guru")))), "approve").andExpect(status().isOk());

        assertThat(owner.fetch("select sequence, level, reason, pep_status, business_date::text, maker, checker, approval_request_id"
                        + " from customer_risk_level order by sequence").map(r -> r.intoList()))
                .containsExactly(
                        List.of(1, "LOW", "Usaha kecil di pasar", "NONE", "2020-01-02", "ujia.teller1", "ujia.hq1", first),
                        List.of(2, "HIGH", "Keluarga pejabat", "FAMILY_OR_ASSOCIATE", "2020-01-02", "ujia.teller1", "ujia.hq1", second));
        view(TELLER, FIRST).andExpect(jsonPath("$.customer.riskLevel").value("HIGH"));
        search(TELLER, Map.of("cifNumber", FIRST)).andExpect(jsonPath("$.content[0].riskLevel").value("HIGH"));
    }

    // R18: searching

    @Test
    void customersAreFoundByNumberNikOrFirstLettersOfTheName() throws Exception {
        registered(1);
        registered(with(person(2), "fullName", "Orang Kedua"));

        for (Map<String, Object> criteria : List.<Map<String, Object>>of(Map.of("cifNumber", SECOND), Map.of("nik", nik(2)),
                Map.of("name", "oRaNg"), Map.of("name", "orang ked", "birthDate", "1985-03-02"))) {
            search(TELLER, criteria).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].cifNumber").value(SECOND))
                    .andExpect(jsonPath("$.content[0].fullName").value("Orang Kedua"))
                    .andExpect(jsonPath("$.content[0].birthDate").value("1985-03-02"))
                    .andExpect(jsonPath("$.content[0].homeBranchCode").value("002"))
                    .andExpect(jsonPath("$.content[0].riskLevel").value("LOW"))
                    .andExpect(jsonPath("$.content[0].nik").value("************0002"))
                    .andExpect(content().string(not(containsString("Ibu Uji"))));
        }
        for (Map<String, Object> criteria : List.<Map<String, Object>>of(Map.of("name", "Kedua"), Map.of("nik", nik(9)),
                Map.of("name", "orang", "birthDate", "1985-03-03"), Map.of("cifNumber", FIRST, "nik", nik(2)))) {
            search(TELLER, criteria).andExpect(status().isOk()).andExpect(jsonPath("$.content").value(empty()));
        }
    }

    @Test
    void wildcardsInANameAreOrdinaryCharacters() throws Exception {
        registered(with(person(1), "fullName", "A_b%c\\d Uji"));
        registered(2);

        search(TELLER, Map.of("name", "a_b%c\\d")).andExpect(jsonPath("$.totalElements").value(1));
        search(TELLER, Map.of("name", "%%%")).andExpect(jsonPath("$.totalElements").value(0));
        search(TELLER, Map.of("name", "___")).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void aSearchIsPaged() throws Exception {
        for (int i = 1; i <= 3; i++) {
            registered(i);
        }

        search(TELLER, Map.of("name", "nasabah"), "page", "1", "size", "2")
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[*].cifNumber").value(contains("0000000003")));
        search(TELLER, Map.of("name", "nasabah")).andExpect(jsonPath("$.size").value(20)).andExpect(jsonPath("$.page").value(0));
        search(TELLER, Map.of("name", "nasabah"), "size", "100").andExpect(status().isOk());
        for (var refused : List.of(List.of("size", "101"), List.of("size", "0"), List.of("page", "-1"))) {
            search(TELLER, Map.of("name", "nasabah"), refused.get(0), refused.get(1)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors").value(hasKey(refused.get(0))));
        }
        search(TELLER, Map.of("name", "nasabah"), "page", "abc").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID"));
    }

    @Test
    void aSearchNeedsACriterion() throws Exception {
        for (Map<String, Object> criteria : List.<Map<String, Object>>of(Map.of(), Map.of("birthDate", "1985-03-02"), Map.of("name", "  "),
                Map.of("name", "na"), Map.of("name", "nasabah", "birthDate", 5000), Map.of("nik", "123"), Map.of("cifNumber", "1"))) {
            search(TELLER, criteria).andExpect(status().isBadRequest());
        }
    }

    // R8, R20, R21: audit

    record Audited(String action, String subjectId, String username, Object requestId) {}

    List<Audited> audited() {
        return owner.fetch("select action, subject_id, username, approval_request_id from audit_record"
                        + " where subject_type = 'CUSTOMER' order by id")
                .map(r -> new Audited((String) r.get(0), (String) r.get(1), (String) r.get(2), r.get(3)));
    }

    @Test
    void registeringAndChangingAreAuditedUnderTheCheckerWithTheValues() throws Exception {
        long created = registered(1);
        long updated = id(change(TELLER, FIRST, body(with(person(1), "occupation", "Guru"))));
        act(SUPERVISOR, updated, "approve").andExpect(status().isOk());

        assertThat(audited()).containsExactly(new Audited("CUSTOMER_CREATED", FIRST, "ujia.hq1", created),
                new Audited("CUSTOMER_UPDATED", FIRST, "ujia.spv1", updated));
        assertThat(owner.fetchSingle("select before::text, after->>'nik', after->>'fullName', after->>'homeBranchCode', after->>'riskLevel'"
                + " from audit_record where action = 'CUSTOMER_CREATED'").intoList())
                .containsExactly(null, nik(1), "Nasabah Uji 1", "002", "LOW");
        // R11: the earlier values stay readable.
        assertThat(owner.fetchSingle("select before->>'occupation', after->>'occupation', after->>'nik', after->>'homeBranchCode'"
                + " from audit_record where action = 'CUSTOMER_UPDATED'").intoList()).containsExactly("Pedagang", "Guru", nik(1), "002");
    }

    @Test
    void searchesAndViewsAreAuditedWithWhatTheyShowed() throws Exception {
        registered(1);
        owner.execute("truncate audit_record");

        search(TELLER, Map.of("nik", nik(1), "name", "nasabah")).andExpect(status().isOk());
        view(SUPERVISOR, FIRST).andExpect(status().isOk());
        view(SUPERVISOR, SECOND).andExpect(status().isNotFound());

        assertThat(audited()).containsExactly(new Audited("CUSTOMER_SEARCHED", null, "ujia.teller1", null),
                new Audited("CUSTOMER_VIEWED", FIRST, "ujia.spv1", null),
                new Audited("CUSTOMER_VIEW_NOT_FOUND", SECOND, "ujia.spv1", null));
        assertThat(owner.fetchSingle("select after->>'nik', after->>'name', after->>'shown' from audit_record"
                + " where action = 'CUSTOMER_SEARCHED'").intoList())
                .containsExactly("************0001", "nasabah", "[\"" + FIRST + "\"]");
    }

    // R22: other modules

    @Test
    void otherModulesFindACustomerByNumber() throws Exception {
        registered(1);
        var teller = staff("ujia", "ujia.teller9", "001", StaffRole.TELLER);

        assertThat(callAs(teller, () -> customers.find(FIRST)))
                .contains(new CustomerSummary(FIRST, "Nasabah Uji 1", "002", RiskLevel.LOW));
        assertThat(callAs(teller, () -> customers.find(SECOND))).isEmpty();
    }

    @Test
    void aNikNeverFitsInTheSearchUrl() throws Exception {
        registered(1);
        // Criteria are read from the body only; the same names as parameters are not criteria.
        mvc.perform(post("/api/customers/search").param("nik", nik(1)).header("Authorization", TELLER)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
    }
}
