package id.cbs.syariah.customer;

import static id.cbs.syariah.customer.CustomerTestData.person;
import static id.cbs.syariah.customer.CustomerTestData.with;
import static id.cbs.syariah.customer.EntityTestData.DIRECTOR;
import static id.cbs.syariah.customer.EntityTestData.at;
import static id.cbs.syariah.customer.EntityTestData.body;
import static id.cbs.syariah.customer.EntityTestData.entity;
import static id.cbs.syariah.customer.EntityTestData.npwp;
import static id.cbs.syariah.security.TestStaff.callAs;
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

/** Issue #42: which roles, branches and tenants reach entities and the requests about them. */
class EntityAccessTests extends EntityApiTest {

    @Autowired
    CustomerRegister register;

    @Autowired
    EntityRegister entityRegister;

    @Autowired
    EntityChangeRequests changeRequests;

    static String as(String role) {
        return TOKENS.bearer("ujia", "ujia.orang", "002", role);
    }

    // R22: roles and branches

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
        registeredEntity(entity(1));

        registerEntity(as(role), body(entity(2))).andExpect(status().is(makes ? 202 : 403));
        changeEntity(as(role), FIRST, body(at(entity(1), "phone", "0210000001"))).andExpect(status().is(makes ? 202 : 403));
        registerEntity(as(role), "{}").andExpect(status().is(makes ? 400 : 403));
        view(as(role), FIRST).andExpect(status().is(looks ? 200 : 403));
        search(as(role), Map.of("npwp", npwp(1))).andExpect(status().is(looks ? 200 : 403));

        long rejected = id(registerEntity(TELLER, body(entity(3))));
        act(as(role), rejected, "reject").andExpect(status().is(checks ? 200 : 403));
        long approved = id(registerEntity(TELLER, body(entity(4))));
        act(as(role), approved, "approve").andExpect(status().is(checks ? 200 : 403));
    }

    @Test
    void aPlatformOperatorReachesNoEntity() throws Exception {
        registeredEntity(entity(1));
        var operator = TOKENS.platformOperatorBearer("platform.op1");

        registerEntity(operator, body(entity(2))).andExpect(status().isForbidden());
        changeEntity(operator, FIRST, body(entity(1))).andExpect(status().isForbidden());
        view(operator, FIRST).andExpect(status().isForbidden());
    }

    @Test
    void anotherBranchsEntityDoesNotExist() throws Exception {
        registeredEntity(entity(1));
        long pending = id(registerEntity(TELLER, body(entity(2))));

        for (var outsider : List.of(TELLER_001, SUPERVISOR_001)) {
            view(outsider, FIRST).andExpect(status().isNotFound());
            for (Map<String, Object> criteria : List.<Map<String, Object>>of(Map.of("cifNumber", FIRST), Map.of("npwp", npwp(1)),
                    Map.of("name", "usaha"))) {
                search(outsider, criteria).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
            }
            requests(outsider).andExpect(jsonPath("$.totalElements").value(0));
            act(outsider, pending, "approve").andExpect(status().isNotFound());
        }
        changeEntity(TELLER_001, FIRST, body(at(entity(1), "phone", "0210000001"))).andExpect(status().isNotFound());
        changeEntity(TOKENS.bearer("ujia", "ujia.ganda", "001", "teller", "hq"), FIRST, body(entity(1))).andExpect(status().isNotFound());

        view(HQ, FIRST).andExpect(status().isOk());
        search(HQ, Map.of("name", "usaha")).andExpect(jsonPath("$.totalElements").value(1));
    }

    // R16: high risk

    @Test
    void onlyHqApprovesAHighRiskEntity() throws Exception {
        long id = id(registerEntity(TELLER, body(at(entity(1), "riskLevel", "HIGH"))));

        act(SUPERVISOR, id, "approve").andExpect(status().isForbidden());
        act(SUPERVISOR, id, "reject").andExpect(status().isForbidden());
        act(HQ, id, "approve").andExpect(status().isOk());
    }

    @Test
    void onlyHqApprovesAChangeToOrFromHighRisk() throws Exception {
        registeredEntity(entity(1));
        for (var level : List.of("HIGH", "MEDIUM")) {
            long id = id(changeEntity(TELLER, FIRST, body(at(entity(1), "riskLevel", level))));
            act(SUPERVISOR, id, "approve").andExpect(status().isForbidden());
            act(HQ, id, "approve").andExpect(status().isOk());
        }
        long id = id(changeEntity(TELLER, FIRST, body(at(entity(1), "riskLevel", "LOW"))));
        act(SUPERVISOR, id, "approve").andExpect(status().isOk());
    }

    // R18: each type has its own address

    @Test
    void anEntityIsNotChangedAsAnIndividualNorTheReverse() throws Exception {
        registeredEntity(entity(1));
        registered(person(1));

        change(TELLER, FIRST, CustomerTestData.body(person(2))).andExpect(status().isNotFound());
        changeEntity(TELLER, SECOND, body(entity(2))).andExpect(status().isNotFound());

        assertThat(owner.fetch("select subject_id from audit_record where action = 'CUSTOMER_CHANGE_NOT_FOUND' order by id")
                .getValues(0, String.class)).containsExactly(FIRST, SECOND);
        assertThat(owner.fetchValue("select count(*) from approval_request where status = 'PENDING'")).isEqualTo(0L);
    }

    // R12: an existing entity of another branch

    @Test
    void onlyTheNumberAndBranchOfAnotherBranchsEntityAreShownAndThatIsAudited() throws Exception {
        registeredEntity(entity(1));

        for (var same : List.of(at(entity(2), "npwp", npwp(1)), at(entity(2), "name", "Usaha Uji 1"))) {
            registerEntity(TELLER_001, body(same)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.existing.length()").value(1))
                    .andExpect(jsonPath("$.existing[0].length()").value(2))
                    .andExpect(jsonPath("$.existing[0].cifNumber").value(FIRST))
                    .andExpect(jsonPath("$.existing[0].homeBranchCode").value("002"))
                    .andExpect(content().string(not(containsString("Usaha"))))
                    .andExpect(content().string(not(containsString(npwp(1)))));
        }

        assertThat(owner.fetch("select username, branch_code, after->>'reason', after->'shown'->0->>'cifNumber' from audit_record"
                        + " where action = 'CUSTOMER_DUPLICATE_FOUND' order by id").map(r -> r.intoList()))
                .containsExactly(List.of("ujia.teller9", "001", "NPWP_TAKEN", FIRST), List.of("ujia.teller9", "001", "POSSIBLE_DUPLICATE", FIRST));
        assertThat(owner.fetchValue("select count(*) from approval_request where status = 'PENDING'")).isEqualTo(0L);
    }

    // R13: a person who is a customer elsewhere

    @Test
    void nobodyIsToldThatAPersonIsACustomerOfAnotherBranch() throws Exception {
        registered(with(person(1), "nik", DIRECTOR, "fullName", "Direktur Uji"));
        owner.execute("truncate audit_record");

        var asked = registerEntity(TELLER_001, body(entity(5))).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.length()").value(1));
        act(HQ, id(asked), "approve").andExpect(status().isOk()).andExpect(content().string(not(containsString(FIRST))));

        view(TELLER_001, SECOND).andExpect(status().isOk()).andExpect(content().string(not(containsString(FIRST))));
        assertThat(owner.fetchValue("select count(*) from audit_record where action = 'CUSTOMER_DUPLICATE_FOUND'")).isEqualTo(0L);
    }

    // R27: tenants

    @Test
    void anotherTenantsEntitiesDoNotExist() throws Exception {
        registeredEntity(entity(1));
        long pending = id(registerEntity(TELLER, body(entity(2))));

        for (var outsider : List.of(TELLER_B, HQ_B)) {
            view(outsider, FIRST).andExpect(status().isNotFound());
            search(outsider, Map.of("name", "usaha")).andExpect(jsonPath("$.totalElements").value(0));
            search(outsider, Map.of("npwp", npwp(1))).andExpect(jsonPath("$.totalElements").value(0));
            requests(outsider).andExpect(jsonPath("$.totalElements").value(0));
        }
        changeEntity(TELLER_B, FIRST, body(entity(1))).andExpect(status().isNotFound());
        act(HQ_B, pending, "approve").andExpect(status().isNotFound());

        // The same entity is a separate customer there, with that tenant's first number.
        act(SUPERVISOR_B, id(registerEntity(TELLER_B, body(entity(1)))), "approve").andExpect(status().isOk());
        assertThat(owner.fetchValue("select cif_number from customer_entity where tenant_id = 'ujib'")).isEqualTo(FIRST);
        assertThat(customers("ujia")).isOne();
    }

    @Test
    void withoutATenantOrInAnotherTenantsNameEveryOperationFails() {
        var teller = staff("ujia", "ujia.teller1", "002", StaffRole.TELLER);
        var submission = new EntitySubmission(EntityTestData.data(entity(1)), null);
        for (Runnable operation : List.<Runnable>of(
                () -> changeRequests.requestRegistration(submission, teller),
                () -> changeRequests.requestChange(FIRST, submission, teller),
                () -> tx.executeWithoutResult(s -> entityRegister.register(null, teller)),
                () -> tx.executeWithoutResult(s -> entityRegister.change(null, teller)))) {
            assertThatThrownBy(operation::run).isInstanceOf(IllegalStateException.class);
            var other = staff("ujib", "ujib.teller1", "002", StaffRole.TELLER);
            assertThatThrownBy(() -> callAs(other, () -> {
                operation.run();
                return null;
            })).isInstanceOf(IllegalStateException.class);
        }
    }
}
