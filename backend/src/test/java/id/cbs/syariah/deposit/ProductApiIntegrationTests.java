package id.cbs.syariah.deposit;

import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.security.StaffRole;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** Issue #53, R1 to R4: products, which only the DPS approves. */
class ProductApiIntegrationTests extends TabunganTest {

    static final String PATH = "/api/tabungan/products";

    static Map<String, Object> product(String code) {
        var p = new LinkedHashMap<String, Object>();
        p.put("code", code);
        p.put("name", "Tabungan Contoh");
        p.put("minimumFirstDeposit", "50000.00");
        p.put("minimumBalance", "10000.50");
        p.put("fatwa", "02/DSN-MUI/IV/2000");
        p.put("opinionNumber", "001/DPS/UJI/2020");
        p.put("opinionDate", "2020-01-02");
        return p;
    }

    static String json(Map<String, Object> body) {
        return JsonMapper.builder().build().writeValueAsString(body);
    }

    ResultActions ask(Map<String, Object> body) throws Exception {
        return send(hq(A), PATH, json(body));
    }

    // R1, R2

    @Test
    void hqAsksAndTheDpsActivatesTheProductWithItsApproval() throws Exception {
        long request = id(ask(product("CONTOH")));
        fetch(teller(A), PATH).andExpect(jsonPath("$[*].code").value(containsInAnyOrder("UJI")));

        fetch(dps(A), "/api/approvals").andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value((int) request))
                .andExpect(jsonPath("$.content[0].kind").value("TABUNGAN_PRODUCT"))
                .andExpect(jsonPath("$.content[0].before").isEmpty())
                .andExpect(jsonPath("$.content[0].after.version").value(1))
                .andExpect(jsonPath("$.content[0].after.minimumBalance").value("10000.50"))
                .andExpect(jsonPath("$.content[0].after.opinionNumber").value("001/DPS/UJI/2020"));
        approve(dps(A), request).andExpect(status().isOk());

        var version = owner.fetchSingle("select * from tabungan_product_version where tenant_id = ? and product_code = 'CONTOH'", A);
        assertThat(version.get("akad")).isEqualTo("WADIAH");
        var approval = owner.fetchSingle("select * from dps_approval where tenant_id = ? and id = ?", A, version.get("dps_approval_id"));
        assertThat(approval.get("subject_type")).isEqualTo("TABUNGAN_PRODUCT");
        assertThat(approval.get("subject_id")).isEqualTo("CONTOH v1");
        assertThat(approval.get("fatwa")).isEqualTo("02/DSN-MUI/IV/2000");
        assertThat(approval.get("opinion_date")).hasToString("2020-01-02");
        assertThat(approval.get("approved_by")).isEqualTo("ujta.dps");
        assertThat(approval.get("business_date")).hasToString("2020-01-03");
        assertThat(approval.get("approval_request_id")).isEqualTo(request);

        fetch(teller(A), PATH).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code").value(containsInAnyOrder("CONTOH", "UJI")))
                .andExpect(jsonPath("$[0].minimumFirstDeposit").value("50000.00"))
                .andExpect(jsonPath("$[0].minimumBalance").value("10000.50"))
                .andExpect(jsonPath("$[0].fatwa").value("02/DSN-MUI/IV/2000"));
    }

    @Test
    void bothMinimumsMayBeZero() throws Exception {
        var body = product("NOL");
        body.put("minimumFirstDeposit", "0");
        body.put("minimumBalance", 0);

        approve(dps(A), id(ask(body))).andExpect(status().isOk());

        var version = owner.fetchSingle("select * from tabungan_product_version where tenant_id = ? and product_code = 'NOL'", A);
        assertThat(version.get("minimum_first_deposit")).hasToString("0.00");
        assertThat(version.get("minimum_balance")).hasToString("0.00");
        approve(supervisor(A), id(send(teller(A), "/api/tabungan", opening(CIF, "NOL")))).andExpect(status().isOk());
        deposit(teller(A), ACCOUNT, "0.01", "k1");
        withdraw(teller(A), ACCOUNT, "0.01", "k2");
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("0");
    }

    @Test
    void theOpinionMayBeDatedOnTheBusinessDate() throws Exception {
        var body = product("CONTOH");
        body.put("opinionDate", DAY_1.toString());

        ask(body).andExpect(status().isAccepted());
    }

    @Test
    void aNewVersionShowsTheOneInForceAndFollowsIt() throws Exception {
        var body = product("UJI");
        long request = id(ask(body));
        fetch(dps(A), "/api/approvals")
                .andExpect(jsonPath("$.content[0].before.version").value(1))
                .andExpect(jsonPath("$.content[0].before.minimumBalance").value("20.00"))
                .andExpect(jsonPath("$.content[0].before.opinionNumber").value("Opini Uji"))
                .andExpect(jsonPath("$.content[0].after.version").value(2));
        ask(body).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PENDING_REQUEST_EXISTS"));

        approve(dps(A), request).andExpect(status().isOk());

        fetch(hq(A), PATH).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].version").value(2));
        // The earlier version stays as it was.
        assertThat(owner.fetchValue("select minimum_balance from tabungan_product_version where tenant_id = ? and version = 1", A))
                .hasToString("20.00");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "null", value = {
        "code | null", "code | kecil", "code | ''", "code | ABCDEFGHIJKLMNOPQRSTU", "name | null", "name | '  '",
        "minimumFirstDeposit | null", "minimumFirstDeposit | -1", "minimumFirstDeposit | 1.001", "minimumBalance | null",
        "minimumBalance | -0.01", "minimumBalance | 100000000000000000", "minimumBalance | seribu", "fatwa | null", "fatwa | ' '",
        "opinionNumber | null", "opinionNumber | ''", "opinionDate | null", "opinionDate | 2020-02-30", "opinionDate | besok",
        // The business date is 3 January.
        "opinionDate | 2020-01-04"})
    void eachMissingOrMalformedFieldIsRefused(String field, String value) throws Exception {
        var body = product("CONTOH");
        body.put(field, value);

        ask(body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID"))
                .andExpect(jsonPath("$.errors.['" + field + "']").exists());
        assertThat(count("approval_request", A)).isZero();
    }

    /** Criterion 8: nothing can carry a rate, not even unnoticed. */
    @ParameterizedTest
    @CsvSource({"rate, 5", "indicativeBonus, 3%", "nisbah, 40"})
    void anUnknownFieldSuchAsARateIsRefused(String field, String value) throws Exception {
        var body = product("CONTOH");
        body.put(field, value);

        ask(body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.other").exists());
        assertThat(count("approval_request", A)).isZero();
    }

    @ParameterizedTest
    @EnumSource(value = StaffRole.class, names = "PLATFORM_OPERATOR", mode = EnumSource.Mode.EXCLUDE)
    void onlyHqAsks(StaffRole role) throws Exception {
        send(staff(A, "ujta.orang", "001", role), PATH, json(product("CONTOH"))).andExpect(status().is(role == StaffRole.HQ ? 202 : 403));
        // Refused before the body is read: no validation details.
        send(staff(A, "ujta.orang", "001", role), PATH, "{}").andExpect(status().is(role == StaffRole.HQ ? 400 : 403));
    }

    // R3, C2

    @ParameterizedTest
    @EnumSource(value = StaffRole.class, names = "PLATFORM_OPERATOR", mode = EnumSource.Mode.EXCLUDE)
    void onlyTheDpsApproves(StaffRole role) throws Exception {
        long request = id(ask(product("CONTOH")));

        approve(staff(A, "ujta.orang", "001", role), request).andExpect(status().is(role == StaffRole.DPS ? 200 : 403));

        assertThat(count("tabungan_product_version", A)).isEqualTo(role == StaffRole.DPS ? 2 : 1);
    }

    @Test
    void theMakerNeverApprovesEvenAsADpsMember() throws Exception {
        var both = staff(A, "ujta.ganda", "001", StaffRole.HQ, StaffRole.DPS);
        long request = id(send(both, PATH, json(product("CONTOH"))));

        approve(both, request).andExpect(status().isForbidden());

        assertThat(count("dps_approval", A)).isOne();
    }

    /** The DPS approval is written first, so a version that cannot be written must take it along. */
    @Test
    void theApprovalAndTheVersionAreRecordedTogetherOrNotAtAll() throws Exception {
        long request = id(ask(product("CONTOH")));
        owner.execute("alter table tabungan_product_version add constraint uji_version_refused check (product_code <> 'CONTOH')");
        try {
            assertThatThrownBy(() -> approve(dps(A), request)).rootCause().hasMessageContaining("uji_version_refused");
        } finally {
            owner.execute("alter table tabungan_product_version drop constraint uji_version_refused");
        }

        assertThat(count("dps_approval", A)).isOne();
        assertThat(count("tabungan_product_version", A)).isOne();
        assertThat(requestStatus(request)).isEqualTo("PENDING");
    }

    @Test
    void aRequestOvertakenByAnotherVersionStaysPendingAndRecordsNoApproval() throws Exception {
        long request = id(ask(product("UJI")));
        TabunganTestData.product(A, "UJI", 2, "0", "0");

        approve(dps(A), request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RECORD_CHANGED"));

        assertThat(requestStatus(request)).isEqualTo("PENDING");
        assertThat(count("dps_approval", A)).isEqualTo(2);
        assertThat(count("tabungan_product_version", A)).isEqualTo(2);
    }
}
