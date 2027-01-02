package id.cbs.syariah.eod;

import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.shared.Money;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;

/** Issue #21, R1, R2, R12 and R16: asking for EOD and looking at its runs, through the API. */
class EodApiIntegrationTests extends EodTest {

    long requests() {
        return (Long) owner.fetchValue("select count(*) from approval_request where tenant_id = ?", A);
    }

    long runs() {
        return (Long) owner.fetchValue("select count(*) from eod_run where tenant_id = ?", A);
    }

    // R1

    @Test
    void askingStartsNothing() throws Exception {
        long id = asked(A, FRIDAY, MONDAY);

        var request = owner.fetchSingle("select * from approval_request where id = ?", id);
        assertThat(request.get("kind")).isEqualTo("EOD_RUN");
        assertThat(request.get("status")).isEqualTo("PENDING");
        assertThat(request.get("after").toString()).contains("2020-01-03", "2020-01-06");
        assertThat(runs()).isZero();
        assertThat(held(A)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = StaffRole.class, names = {"HQ", "PLATFORM_OPERATOR"}, mode = EnumSource.Mode.EXCLUDE)
    void onlyHqMayAskAndLook(StaffRole role) throws Exception {
        var other = staff(A, A + ".lain", "001", role);

        // An invalid request too, so that the answer gives no validation details.
        mvc.perform(post("/api/eod/runs").header("Authorization", bearer(other)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        ask(other, FRIDAY, MONDAY).andExpect(status().isForbidden());
        fetch(other, "/api/eod").andExpect(status().isForbidden());
        fetch(other, "/api/eod/runs").andExpect(status().isForbidden());
        assertThat(requests()).isZero();
    }

    @Test
    void aPlatformOperatorIsRefused() throws Exception {
        var token = TOKENS.platformOperatorBearer("platform.op1");
        for (var path : List.of("/api/eod", "/api/eod/runs")) {
            var answer = mvc.perform(get(path).header("Authorization", token)).andReturn().getResponse();
            assertThat(answer.getStatus()).as(path).isEqualTo(403);
        }
        mvc.perform(post("/api/eod/runs").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"businessDate\": \"2020-01-03\", \"nextBusinessDate\": \"2020-01-06\"}")).andExpect(status().isForbidden());
        assertThat(requests()).isZero();
    }

    @Test
    void onlyAnotherHqStaffMemberMayApprove() throws Exception {
        long id = asked(A, FRIDAY, MONDAY);

        approve(hq1(A), id).andExpect(status().isForbidden());
        approve(staff(A, A + ".spv", "001", StaffRole.SUPERVISOR), id).andExpect(status().isForbidden());
        approve(hq2(B), id).andExpect(status().isNotFound());
        assertThat(runs()).isZero();
        approve(hq2(A), id).andExpect(status().isOk());
        assertThat(awaitEnd(latestRun(A).get("id", Long.class)).get("status")).isEqualTo("COMPLETED");
    }

    // R2

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 15})
    void theNextDateMustBeOneToFourteenDaysLater(int days) throws Exception {
        ask(hq1(A), FRIDAY, FRIDAY.plusDays(days)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID")).andExpect(jsonPath("$.errors.nextBusinessDate").exists());
        assertThat(requests()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 14})
    void oneAndFourteenDaysAreAllowed(int days) throws Exception {
        ask(hq1(A), FRIDAY, FRIDAY.plusDays(days)).andExpect(status().isAccepted());
    }

    @Test
    void bothDatesAreRequiredAndMustBeDates() throws Exception {
        for (var body : List.of("{}", "{\"businessDate\": \"2020-01-03\"}",
                "{\"businessDate\": \"kemarin\", \"nextBusinessDate\": \"2020-01-06\"}")) {
            mvc.perform(post("/api/eod/runs").header("Authorization", bearer(hq1(A))).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID"));
        }
    }

    @Test
    void onlyTheCurrentBusinessDateCanBeClosed() throws Exception {
        for (var date : List.of(FRIDAY.minusDays(1), MONDAY)) {
            ask(hq1(A), date, date.plusDays(1)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("BUSINESS_DATE_CHANGED"));
        }
        assertThat(requests()).isZero();
    }

    @Test
    void theDateIsCheckedAgainAtApproval() throws Exception {
        long id = asked(A, FRIDAY, MONDAY);
        owner.execute("update business_date set business_date = ? where tenant_id = ?", MONDAY, A);

        approve(hq2(A), id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUSINESS_DATE_CHANGED"));

        assertThat(runs()).isZero();
        assertThat(held(A)).isFalse();
        assertThat(owner.fetchValue("select status from approval_request where id = ?", id)).isEqualTo("PENDING");
    }

    @Test
    void aSecondRequestForTheSameDateWaitsForTheFirst() throws Exception {
        asked(A, FRIDAY, MONDAY);
        ask(hq2(A), FRIDAY, TUESDAY).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PENDING_REQUEST_EXISTS"));
    }

    // R12

    @Test
    void aClosedDateCannotBeClosedAgain() throws Exception {
        deposit(A, "k1", "002", "100");
        close(A, FRIDAY, MONDAY);
        var before = List.of(snapshot(A, FRIDAY), runs(), requests(), businessDate(A));

        ask(hq1(A), FRIDAY, MONDAY).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUSINESS_DATE_CHANGED"));

        assertThat(List.of(snapshot(A, FRIDAY), runs(), requests(), businessDate(A))).isEqualTo(before);
    }

    // R16

    @Test
    void hqSeesTheDateAndTheLatestRun() throws Exception {
        fetch(hq1(A), "/api/eod").andExpect(status().isOk())
                .andExpect(jsonPath("$.businessDate").value("2020-01-03")).andExpect(jsonPath("$.latestRun").value(nullValue()));
        deposit(A, "k1", "002", "100");
        testProduct.add(A, "002", Money.of("0.50"));
        var run = close(A, FRIDAY, MONDAY);

        fetch(hq1(A), "/api/eod").andExpect(status().isOk())
                .andExpect(jsonPath("$.businessDate").value("2020-01-03"))
                .andExpect(jsonPath("$.latestRun.id").value(run.get("id")))
                .andExpect(jsonPath("$.latestRun.businessDate").value("2020-01-03"))
                .andExpect(jsonPath("$.latestRun.nextBusinessDate").value("2020-01-06"))
                .andExpect(jsonPath("$.latestRun.status").value("FAILED"))
                .andExpect(jsonPath("$.latestRun.startedAt").exists())
                .andExpect(jsonPath("$.latestRun.endedAt").exists())
                .andExpect(jsonPath("$.latestRun.approvalRequestId").value(run.get("approval_request_id")))
                .andExpect(jsonPath("$.latestRun.failureCode").value("CONTROL_ACCOUNT_MISMATCH"))
                .andExpect(jsonPath("$.latestRun.mismatches.length()").value(1))
                .andExpect(jsonPath("$.latestRun.mismatches[0].product").value("PRODUK_UJI"))
                .andExpect(jsonPath("$.latestRun.mismatches[0].branchCode").value("002"))
                .andExpect(jsonPath("$.latestRun.mismatches[0].glAccountCode").value("230.01"))
                .andExpect(jsonPath("$.latestRun.mismatches[0].subledger").value("-100.50"))
                .andExpect(jsonPath("$.latestRun.mismatches[0].controlAccount").value("-100.00"));
    }

    @Test
    void runsAreListedNewestFirstInPages() throws Exception {
        var ids = new ArrayList<Integer>();
        LocalDate date = FRIDAY;
        for (int i = 0; i < 3; i++) {
            ids.addFirst(close(A, date, date.plusDays(1)).get("id", Integer.class));
            date = date.plusDays(1);
        }
        close(B, FRIDAY, MONDAY);

        fetch(hq1(A), "/api/eod/runs?size=2").andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(contains(ids.get(0), ids.get(1))))
                .andExpect(jsonPath("$.content[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.totalElements").value(3));
        fetch(hq1(A), "/api/eod/runs?size=2&page=1").andExpect(jsonPath("$.content[*].id").value(contains(ids.get(2))));
        fetch(hq1(A), "/api/eod/runs").andExpect(jsonPath("$.size").value(20));
        fetch(hq1(A), "/api/eod/runs?size=100").andExpect(status().isOk());
        for (var bad : List.of("size=0", "size=101", "page=-1", "page=x")) {
            fetch(hq1(A), "/api/eod/runs?" + bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID"));
        }
    }

    @Test
    void viewsAreAudited() throws Exception {
        fetch(hq1(A), "/api/eod");
        fetch(hq1(A), "/api/eod/runs?size=5");

        assertThat(owner.fetch("select action, username, actor_kind, after->>'size' as size from audit_record order by id"))
                .extracting(r -> r.get("action"), r -> r.get("username"), r -> r.get("actor_kind"), r -> r.get("size"))
                .containsExactly(tuple("EOD_VIEWED", A + ".hq1", "STAFF", null), tuple("EOD_RUN_LISTED", A + ".hq1", "STAFF", "5"));
    }
}
