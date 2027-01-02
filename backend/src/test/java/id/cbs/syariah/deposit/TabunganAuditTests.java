package id.cbs.syariah.deposit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.util.List;
import org.jooq.Record;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** Issue #53, R26: every action on a product or account is in the audit log, with who and what. */
class TabunganAuditTests extends TabunganTest {

    Record only(String action) {
        return owner.fetchSingle("select * from audit_record where tenant_id = ? and action = ?", A, action);
    }

    void assertRecorded(String action, String username, String branch, String subjectType, String subject, Long request) {
        var record = only(action);
        assertThat(record.get("username")).isEqualTo(username);
        assertThat(record.get("branch_code")).isEqualTo(branch);
        assertThat(record.get("subject_type")).isEqualTo(subjectType);
        assertThat(record.get("subject_id")).isEqualTo(subject);
        assertThat(record.get("business_date")).hasToString("2020-01-03");
        assertThat(record.get("approval_request_id")).isEqualTo(request);
    }

    Object after(String action, String path) {
        return JsonPath.read(String.valueOf(only(action).get("after")), path);
    }

    @Test
    void aProductAndAnOpeningCarryTheirRequest() throws Exception {
        long product = id(send(hq(A), "/api/tabungan/products", ProductApiIntegrationTests.json(ProductApiIntegrationTests.product("UJI"))));
        approve(dps(A), product).andExpect(status().isOk());
        assertRecorded("TABUNGAN_PRODUCT_ACTIVATED", "ujta.dps", "001", "TABUNGAN_PRODUCT", "UJI", product);
        assertThat(after("TABUNGAN_PRODUCT_ACTIVATED", "$.version")).isEqualTo(2);
        assertThat(only("TABUNGAN_PRODUCT_ACTIVATED").get("before")).asString().contains("Opini Uji");
        assertThat(only("DPS_APPROVAL_RECORDED").get("approval_request_id")).isEqualTo(product);

        long opening = id(send(teller(A), "/api/tabungan", opening(CIF, "UJI")));
        approve(supervisor(A), opening).andExpect(status().isOk());
        assertRecorded("TABUNGAN_OPENED", "ujta.spv", "002", "TABUNGAN", ACCOUNT, opening);
        assertThat(after("TABUNGAN_OPENED", "$.cifNumber")).isEqualTo(CIF);
        assertThat(after("TABUNGAN_OPENED", "$.akadConfirmed")).isEqualTo(true);
    }

    @Test
    void movementsAndLooksAreRecorded() throws Exception {
        open(A, CIF);
        deposit(teller(A), ACCOUNT, "100", "k1");
        withdraw(teller(A), ACCOUNT, "30", "k2");
        // A repeat moves nothing, so it adds nothing.
        withdraw(teller(A), ACCOUNT, "30", "k2");

        assertRecorded("TABUNGAN_DEPOSITED", "ujta.teller", "002", "TABUNGAN", ACCOUNT, null);
        assertRecorded("TABUNGAN_WITHDRAWN", "ujta.teller", "002", "TABUNGAN", ACCOUNT, null);
        assertThat(after("TABUNGAN_WITHDRAWN", "$.journalNumber")).isEqualTo(2);
        for (var expected : List.of(List.of("TABUNGAN_DEPOSITED", "100", "100"), List.of("TABUNGAN_WITHDRAWN", "30", "70"))) {
            var action = expected.getFirst();
            assertThat(new BigDecimal(after(action, "$.amount").toString())).isEqualByComparingTo(expected.get(1));
            assertThat(new BigDecimal(after(action, "$.balance").toString())).isEqualByComparingTo(expected.get(2));
            assertThat(after(action, "$.cashBranchCode")).isEqualTo("002");
        }

        fetch(supervisor(A), "/api/tabungan?cifNumber=" + CIF).andExpect(status().isOk());
        assertRecorded("TABUNGAN_LISTED", "ujta.spv", "002", "CUSTOMER", CIF, null);
        fetch(supervisor(A), "/api/tabungan/" + ACCOUNT + "?from=2020-01-01").andExpect(status().isOk());
        assertRecorded("TABUNGAN_VIEWED", "ujta.spv", "002", "TABUNGAN", ACCOUNT, null);
        assertThat(after("TABUNGAN_VIEWED", "$.from")).isEqualTo("2020-01-01");
    }

    @Test
    void looksThatFindNothingAreRecordedToo() throws Exception {
        open(A, OTHER);

        ResultActions[] answers = {fetch(teller(A), "/api/tabungan?cifNumber=" + OTHER), fetch(teller(A), "/api/tabungan/" + ACCOUNT)};

        for (var answer : answers) {
            answer.andExpect(status().isNotFound());
        }
        assertRecorded("TABUNGAN_LIST_NOT_FOUND", "ujta.teller", "002", "CUSTOMER", OTHER, null);
        assertRecorded("TABUNGAN_VIEW_NOT_FOUND", "ujta.teller", "002", "TABUNGAN", ACCOUNT, null);
    }
}
