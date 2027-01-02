package id.cbs.syariah.deposit;

import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.shared.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.ResultActions;

/** Issue #53, R4 to R11: opening an account. */
class OpeningApiIntegrationTests extends TabunganTest {

    static final String PATH = "/api/tabungan";

    ResultActions ask(String body) throws Exception {
        return send(teller(A), PATH, body);
    }

    // R5 to R8

    @Test
    void anApprovedRequestOpensTheAccount() throws Exception {
        long request = id(ask(opening(CIF, "UJI")));
        assertThat(count("tabungan_account", A)).isZero();
        fetch(supervisor(A), "/api/approvals")
                .andExpect(jsonPath("$.content[0].kind").value("TABUNGAN_OPEN"))
                .andExpect(jsonPath("$.content[0].before").isEmpty())
                .andExpect(jsonPath("$.content[0].after.fullName").value("Nasabah Uji 1"))
                .andExpect(jsonPath("$.content[0].after.cifNumber").value(CIF))
                .andExpect(jsonPath("$.content[0].after.riskLevel").value("LOW"))
                .andExpect(jsonPath("$.content[0].after.productCode").value("UJI"))
                .andExpect(jsonPath("$.content[0].after.minimumFirstDeposit").value("100.00"))
                .andExpect(jsonPath("$.content[0].after.akadConfirmed").value(true));
        // Approved on a later date than it was asked.
        businessDate(A, DAY_2);

        approve(supervisor(A), request).andExpect(status().isOk());

        var account = owner.fetchSingle("select * from tabungan_account where tenant_id = ?", A);
        assertThat(account.get("account_number")).isEqualTo(ACCOUNT);
        assertThat(account.get("cif_number")).isEqualTo(CIF);
        assertThat(account.get("product_code")).isEqualTo("UJI");
        assertThat(account.get("product_version")).isEqualTo(1);
        assertThat(account.get("branch_code")).isEqualTo("002");
        assertThat(account.get("opened_on")).hasToString("2020-01-06");
        assertThat(account.get("balance")).hasToString("0.00");
        assertThat(account.get("akad_confirmed")).isEqualTo(true);
        assertThat(account.get("maker")).isEqualTo("ujta.teller");
        assertThat(account.get("checker")).isEqualTo("ujta.spv");
        assertThat(account.get("approval_request_id")).isEqualTo(request);
    }

    @Test
    void anEntityOpensOneToo() throws Exception {
        TabunganTestData.entity(A, "0000000004", "002");
        long request = id(send(staff(A, "ujta.bo", "002", StaffRole.BACKOFFICE), PATH, opening("0000000004", "UJI")));

        approve(hq(A), request).andExpect(status().isOk());

        assertThat(owner.fetchValue("select cif_number from tabungan_account where tenant_id = ?", A)).isEqualTo("0000000004");
    }

    @Test
    void aCustomerOfAnotherBranchDoesNotExistAndTheAttemptIsRecorded() throws Exception {
        var unknown = ask(opening("0000000099", "UJI")).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        var elsewhere = ask(opening(OTHER, "UJI")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND")).andReturn().getResponse().getContentAsString();
        assertThat(elsewhere).isEqualTo(unknown);
        // Whoever makes a request makes it in their own branch, even when they are also HQ.
        send(staff(A, "ujta.ganda", "002", StaffRole.TELLER, StaffRole.HQ), PATH, opening(OTHER, "UJI")).andExpect(status().isNotFound());

        assertThat(count("approval_request", A)).isZero();
        assertThat(owner.fetch("select subject_id from audit_record where action = 'TABUNGAN_OPEN_NOT_FOUND' order by id").getValues(0, String.class))
                .containsExactly("0000000099", OTHER, OTHER);
    }

    @Test
    void anUnknownProductIsRefused() throws Exception {
        // It exists, but for the other tenant only.
        TabunganTestData.product(B, "LAIN", 1, "0", "0");

        ask(opening(CIF, "LAIN")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.productCode").exists());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ", \"akadConfirmed\": null", ", \"akadConfirmed\": false", ", \"akadConfirmed\": 1", ", \"akadConfirmed\": \"true\""})
    void theAkadMustBeConfirmed(String confirmation) throws Exception {
        ask("{\"cifNumber\": \"" + CIF + "\", \"productCode\": \"UJI\"" + confirmation + "}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.akadConfirmed").exists());
        assertThat(count("approval_request", A)).isZero();
    }

    @Test
    void malformedRequestsNameTheFieldAndNeverRepeatTheValue() throws Exception {
        ask("{\"cifNumber\": \"rahasia\", \"productCode\": \"UJI\", \"akadConfirmed\": true}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.cifNumber").exists()).andExpect(content().string(not(containsString("rahasia"))));
        ask("rahasia").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID"))
                .andExpect(content().string(not(containsString("rahasia"))));
    }

    // R7, C3

    @Test
    void onlyHqApprovesForAHighRiskCustomer() throws Exception {
        long request = id(ask(opening(HIGH, "UJI")));
        assertThat(owner.fetchValue("select kind from approval_request where id = ?", request)).isEqualTo("TABUNGAN_OPEN_HIGH_RISK");

        approve(supervisor(A), request).andExpect(status().isForbidden());
        assertThat(count("tabungan_account", A)).isZero();
        approve(hq(A), request).andExpect(status().isOk());
        assertThat(count("tabungan_account", A)).isOne();
    }

    @ParameterizedTest
    @EnumSource(value = StaffRole.class, names = "PLATFORM_OPERATOR", mode = EnumSource.Mode.EXCLUDE)
    void onlySupervisorsAndHqApproveAndOnlyHqAtHighRisk(StaffRole role) throws Exception {
        long ordinary = id(ask(opening(CIF, "UJI")));
        long high = id(ask(opening(HIGH, "UJI")));
        var checker = staff(A, "ujta.orang", "002", role);
        boolean approvesOrdinary = role == StaffRole.SUPERVISOR || role == StaffRole.HQ;

        approve(checker, ordinary).andExpect(status().is(approvesOrdinary ? 200 : 403));
        approve(checker, high).andExpect(status().is(role == StaffRole.HQ ? 200 : 403));

        assertThat(count("tabungan_account", A)).isEqualTo(role == StaffRole.HQ ? 2 : approvesOrdinary ? 1 : 0);
    }

    @Test
    void theMakerNeverApproves() throws Exception {
        var both = staff(A, "ujta.ganda", "002", StaffRole.TELLER, StaffRole.SUPERVISOR);
        long request = id(send(both, PATH, opening(CIF, "UJI")));

        approve(both, request).andExpect(status().isForbidden());
        // Another branch's supervisor does not even see it.
        approve(staff(A, "ujta.spv1", "001", StaffRole.SUPERVISOR), request).andExpect(status().isNotFound());
        approve(supervisor(A), request).andExpect(status().isOk());
    }

    // R4, R9

    @Test
    void aNewerProductVersionStopsTheApprovalButNotEarlierAccounts() throws Exception {
        open(A, CIF);
        long request = id(ask(opening(CIF, "UJI")));
        TabunganTestData.product(A, "UJI", 2, "500", "50");

        approve(supervisor(A), request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RECORD_CHANGED"));

        assertThat(requestStatus(request)).isEqualTo("PENDING");
        assertThat(count("tabungan_account", A)).isOne();
        // The earlier account keeps the terms it was opened under.
        fetch(teller(A), PATH + "/" + ACCOUNT).andExpect(jsonPath("$.product.version").value(1))
                .andExpect(jsonPath("$.product.minimumFirstDeposit").value("100.00"));
        assertThat(deposit(teller(A), ACCOUNT, "100", "k1").balance()).isEqualTo(Money.of(100));
    }

    @Test
    void aCustomerWhoBecameHighRiskNeedsHq() throws Exception {
        long request = id(ask(opening(CIF, "UJI")));
        TabunganTestData.riskLevel(A, CIF, 2, "HIGH");

        approve(supervisor(A), request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RISK_LEVEL_CHANGED"));
        assertThat(requestStatus(request)).isEqualTo("PENDING");

        approve(hq(A), request).andExpect(status().isOk());
        assertThat(count("tabungan_account", A)).isOne();
    }

    // R10, R11

    @Test
    void numbersFollowEachOtherAndAFailedApprovalUsesNone() throws Exception {
        assertThat(open(A, CIF)).isEqualTo(ACCOUNT);
        long failing = id(ask(opening(HIGH, "UJI")));
        owner.execute("delete from tabungan_counter where tenant_id = ?", A);
        // The number the counter now gives is taken, so the approval fails after it was drawn.
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> approve(hq(A), failing)).rootCause().hasMessageContaining("tabungan_account_pkey");
        assertThat(count("tabungan_counter", A)).isZero();
        owner.execute("insert into tabungan_counter (tenant_id, last_number) values (?, 1)", A);

        approve(hq(A), failing).andExpect(status().isOk());

        assertThat(owner.fetch("select account_number from tabungan_account where tenant_id = ? order by 1", A).getValues(0, String.class))
                .containsExactly(ACCOUNT, ACCOUNT_2);
    }

    @Test
    void oneRequestPerCustomerAndProductIsPendingButACustomerMayHaveSeveralAccounts() throws Exception {
        TabunganTestData.product(A, "LAIN", 1, "0", "0");
        long request = id(ask(opening(CIF, "UJI")));

        ask(opening(CIF, "UJI")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PENDING_REQUEST_EXISTS"));
        ask(opening(CIF, "LAIN")).andExpect(status().isAccepted());
        ask(opening(HIGH, "UJI")).andExpect(status().isAccepted());

        approve(supervisor(A), request).andExpect(status().isOk());
        open(A, CIF);
        assertThat(owner.fetchValue("select count(*) from tabungan_account where tenant_id = ? and cif_number = ? and product_code = 'UJI'",
                A, CIF)).isEqualTo(2L);
    }
}
