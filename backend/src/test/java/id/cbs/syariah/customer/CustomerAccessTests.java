package id.cbs.syariah.customer;

import static id.cbs.syariah.customer.CustomerTestData.body;
import static id.cbs.syariah.customer.CustomerTestData.nik;
import static id.cbs.syariah.customer.CustomerTestData.person;
import static id.cbs.syariah.customer.CustomerTestData.with;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.security.StaffRole;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Issue #35: which roles, branches and tenants reach customers and the requests about them. */
class CustomerAccessTests extends CustomerApiTest {

    @Autowired
    CustomerRegister register;

    @Autowired
    CustomerChangeRequests changeRequests;

    static String as(String role) {
        return TOKENS.bearer("ujia", "ujia.orang", "002", role);
    }

    // R15, R16: roles

    @ParameterizedTest
    @CsvSource({
        // role, may register and change, may approve, may look
        "teller, true, false, true",
        "backoffice, true, false, true",
        "supervisor, false, true, true",
        "hq, false, true, true",
        "accounting, false, false, false",
        "dps, false, false, false"
    })
    void eachRoleDoesOnlyItsPart(String role, boolean makes, boolean checks, boolean looks) throws Exception {
        registered(1);

        register(as(role), body(person(2))).andExpect(status().is(makes ? 202 : 403));
        change(as(role), FIRST, body(with(person(1), "occupation", "Guru"))).andExpect(status().is(makes ? 202 : 403));
        view(as(role), FIRST).andExpect(status().is(looks ? 200 : 403));
        search(as(role), Map.of("cifNumber", FIRST)).andExpect(status().is(looks ? 200 : 403));

        long id = id(register(TELLER, body(person(3))));
        act(as(role), id, "reject").andExpect(status().is(checks ? 200 : 403));
        long other = id(register(TELLER, body(person(4))));
        act(as(role), other, "approve").andExpect(status().is(checks ? 200 : 403));
    }

    @Test
    void aRefusedRoleNeverSeesValidationDetails() throws Exception {
        register(SUPERVISOR, "{}").andExpect(status().isForbidden());
        change(SUPERVISOR, FIRST, "{}").andExpect(status().isForbidden());
        search(as("dps"), Map.of()).andExpect(status().isForbidden());
    }

    @Test
    void aPlatformOperatorReachesNoCustomer() throws Exception {
        registered(1);
        var operator = TOKENS.platformOperatorBearer("platform.op1");

        register(operator, body(person(2))).andExpect(status().isForbidden());
        change(operator, FIRST, body(person(1))).andExpect(status().isForbidden());
        view(operator, FIRST).andExpect(status().isForbidden());
        search(operator, Map.of("cifNumber", FIRST)).andExpect(status().isForbidden());
    }

    @Test
    void theMakerCannotApproveEvenWhenTheyMayCheck() throws Exception {
        var both = TOKENS.bearer("ujia", "ujia.ganda", "002", "teller", "supervisor");
        long id = id(register(both, body(person(1))));

        act(both, id, "approve").andExpect(status().isForbidden());
        act(SUPERVISOR, id, "approve").andExpect(status().isOk());
    }

    // R14: high risk

    @Test
    void onlyHqApprovesAHighRiskRegistration() throws Exception {
        long id = id(register(TELLER, body(with(person(1), "riskLevel", "HIGH"))));

        act(SUPERVISOR, id, "approve").andExpect(status().isForbidden());
        act(SUPERVISOR, id, "reject").andExpect(status().isForbidden());
        act(HQ, id, "approve").andExpect(status().isOk());
    }

    @Test
    void onlyHqApprovesAChangeToOrFromHighRisk() throws Exception {
        registered(1);
        for (var level : List.of("HIGH", "MEDIUM")) {
            long id = id(change(TELLER, FIRST, body(with(person(1), "riskLevel", level))));
            act(SUPERVISOR, id, "approve").andExpect(status().isForbidden());
            act(HQ, id, "approve").andExpect(status().isOk());
        }
        // Neither high before nor after.
        long id = id(change(TELLER, FIRST, body(with(person(1), "riskLevel", "LOW"))));
        act(SUPERVISOR, id, "approve").andExpect(status().isOk());
    }

    // R16: branches

    @Test
    void anotherBranchsCustomerDoesNotExist() throws Exception {
        registered(1);

        for (var outsider : List.of(TELLER_001, SUPERVISOR_001)) {
            view(outsider, FIRST).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
            for (Map<String, Object> criteria : List.<Map<String, Object>>of(Map.of("cifNumber", FIRST), Map.of("nik", nik(1)),
                    Map.of("name", "nasabah"))) {
                search(outsider, criteria).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
            }
        }
        change(TELLER_001, FIRST, body(with(person(1), "occupation", "Guru"))).andExpect(status().isNotFound());
        assertThat(owner.fetchValue("select count(*) from approval_request where status = 'PENDING'")).isEqualTo(0L);

        view(HQ, FIRST).andExpect(status().isOk());
        search(HQ, Map.of("name", "nasabah")).andExpect(jsonPath("$.totalElements").value(1));
    }

    /** HQ sees every branch's customers, but whoever makes a change makes it in their own branch. */
    @Test
    void aMakerWhoIsAlsoHqChangesOnlyTheirOwnBranchsCustomers() throws Exception {
        registered(1);
        var guru = body(with(person(1), "occupation", "Guru"));

        change(TOKENS.bearer("ujia", "ujia.ganda", "001", "teller", "hq"), FIRST, guru).andExpect(status().isNotFound());
        change(TOKENS.bearer("ujia", "ujia.ganda", "002", "teller", "hq"), FIRST, guru).andExpect(status().isAccepted());
    }

    @Test
    void askingToChangeACustomerThatIsNotThereIsAudited() throws Exception {
        registered(1);

        change(TELLER_001, FIRST, body(person(1))).andExpect(status().isNotFound());
        change(TELLER, SECOND, body(person(2))).andExpect(status().isNotFound());

        assertThat(owner.fetch("select username, subject_id from audit_record where action = 'CUSTOMER_CHANGE_NOT_FOUND' order by id")
                .map(r -> r.intoList())).containsExactly(List.of("ujia.teller9", FIRST), List.of("ujia.teller1", SECOND));
    }

    // R17: requests

    @ParameterizedTest
    @ValueSource(strings = {"approve", "reject", "withdraw"})
    void anotherBranchNeitherSeesNorDecidesARequest(String action) throws Exception {
        registered(1);
        long registration = id(register(TELLER, body(person(2))));
        long change = id(change(TELLER, FIRST, body(with(person(1), "occupation", "Guru"))));
        // The maker, moved to the other branch, is an outsider too.
        for (var outsider : List.of(TELLER_001, SUPERVISOR_001, TOKENS.bearer("ujia", "ujia.teller1", "001", "teller"))) {
            requests(outsider).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
            act(outsider, registration, action).andExpect(status().isNotFound());
            act(outsider, change, action).andExpect(status().isNotFound());
        }

        assertThat(requestStatus(registration)).isEqualTo("PENDING");
        assertThat(requestStatus(change)).isEqualTo("PENDING");
        requests(SUPERVISOR).andExpect(jsonPath("$.totalElements").value(3));
    }

    // R8: an existing customer of another branch

    @Test
    void onlyTheNumberAndBranchOfAnotherBranchsCustomerAreShownAndThatIsAudited() throws Exception {
        registered(1);

        register(TELLER_001, body(with(person(2), "nik", nik(1)))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.existing.length()").value(1))
                .andExpect(jsonPath("$.existing[0].length()").value(2))
                .andExpect(jsonPath("$.existing[0].cifNumber").value(FIRST))
                .andExpect(jsonPath("$.existing[0].homeBranchCode").value("002"))
                .andExpect(content().string(not(containsString("Nasabah"))))
                .andExpect(content().string(not(containsString(nik(1)))));
        register(TELLER_001, body(with(person(2), "fullName", "Nasabah Uji 1"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.existing[0].length()").value(2));

        assertThat(owner.fetch("select username, branch_code, after->>'reason', after->'shown'->0->>'cifNumber',"
                        + " after->'shown'->0->>'homeBranchCode' from audit_record where action = 'CUSTOMER_DUPLICATE_FOUND' order by id")
                .map(r -> r.intoList())).containsExactly(
                        List.of("ujia.teller9", "001", "NIK_TAKEN", FIRST, "002"),
                        List.of("ujia.teller9", "001", "POSSIBLE_DUPLICATE", FIRST, "002"));
        assertThat(owner.fetchValue("select count(*) from approval_request where status = 'PENDING'")).isEqualTo(0L);
    }

    @Test
    void aRefusedChangeIsAuditedUnderTheCustomerItWasFor() throws Exception {
        registered(1);
        registered(2);

        change(TELLER, SECOND, body(with(person(2), "nik", nik(1)))).andExpect(status().isConflict());

        assertThat(owner.fetchSingle("select subject_id, username, after->>'reason', after->'shown'->0->>'cifNumber' from audit_record"
                + " where action = 'CUSTOMER_DUPLICATE_FOUND'").intoList()).containsExactly(SECOND, "ujia.teller1", "NIK_TAKEN", FIRST);
    }

    // R23: tenants

    @Test
    void anotherTenantsCustomersDoNotExist() throws Exception {
        registered(1);
        long pending = id(register(TELLER, body(person(2))));

        for (var outsider : List.of(TELLER_B, HQ_B)) {
            view(outsider, FIRST).andExpect(status().isNotFound());
            search(outsider, Map.of("name", "nasabah")).andExpect(jsonPath("$.totalElements").value(0));
            requests(outsider).andExpect(jsonPath("$.totalElements").value(0));
        }
        change(TELLER_B, FIRST, body(person(1))).andExpect(status().isNotFound());
        act(HQ_B, pending, "approve").andExpect(status().isNotFound());

        // The same person, with the same NIK, is a separate customer there, with that tenant's first number.
        act(SUPERVISOR_B, id(register(TELLER_B, body(person(1)))), "approve").andExpect(status().isOk());
        assertThat(owner.fetchValue("select cif_number from customer where tenant_id = 'ujib'")).isEqualTo(FIRST);
        assertThat(customers("ujia")).isOne();
    }

    @Test
    void withoutATenantOrInAnotherTenantsNameEveryOperationFails() {
        var teller = staff("ujia", "ujia.teller1", "002", StaffRole.TELLER);
        var submission = new CustomerSubmission(CustomerTestData.data(person(1)), null);
        var search = new CustomerSearch(FIRST, null, null, null, null);
        for (Runnable operation : List.<Runnable>of(
                () -> register.find(FIRST),
                () -> register.view(FIRST, teller),
                () -> register.search(search, 0, 20, teller),
                () -> changeRequests.requestRegistration(submission, teller),
                () -> changeRequests.requestChange(FIRST, submission, teller))) {
            assertThatThrownBy(operation::run).isInstanceOf(IllegalStateException.class);
        }
        var other = staff("ujib", "ujib.teller1", "002", StaffRole.TELLER);
        assertThatThrownBy(() -> id.cbs.syariah.security.TestStaff.callAs(other, () -> register.view(FIRST, teller)))
                .isInstanceOf(IllegalStateException.class);
    }
}
