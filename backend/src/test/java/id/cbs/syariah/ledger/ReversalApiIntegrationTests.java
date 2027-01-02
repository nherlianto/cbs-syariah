package id.cbs.syariah.ledger;

import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.security.StaffRole;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.MediaType;

/** Issue #20: asking for a reversal and checking it, through the real security filter chain. */
class ReversalApiIntegrationTests extends ReversalTest {

    // R1

    @Test
    void accountingAndHqMayAskAndNothingIsPostedYet() throws Exception {
        long first = deposit(A, "k1");
        long second = deposit(A, "k2");

        long request = asked(accounting(A), first);
        asked(hq(A), second);

        assertThat(journals(A)).isEqualTo(2);
        assertThat(statusOf(request)).isEqualTo("PENDING");
        assertThat(wadiahKeeper.asked).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = StaffRole.class, names = {"TELLER", "SUPERVISOR", "BACKOFFICE", "DPS"})
    void everyOtherRoleIsRefusedBeforeTheBodyAndTheNumberAreLookedAt(StaffRole role) throws Exception {
        long number = deposit(A, "k1");
        var other = staff(A, A + ".lain", "002", role);

        ask(other, number, BODY).andExpect(status().isForbidden());
        ask(other, number, "{").andExpect(status().isForbidden());
        ask(other, 99, BODY).andExpect(status().isForbidden());
        ask(other, "bukan-angka", BODY).andExpect(status().isForbidden());

        assertThat(owner.fetchValue("select count(*) from approval_request where tenant_id = ?", A)).isEqualTo(0L);
    }

    @Test
    void aPlatformOperatorOrAnonymousCallerCannotAsk() throws Exception {
        deposit(A, "k1");

        mvc.perform(post("/api/journals/1/reversals").header("Authorization", TOKENS.platformOperatorBearer("platform.op1"))
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
        mvc.perform(post("/api/journals/1/reversals").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }

    // R2

    @Test
    void theReasonIsRequired() throws Exception {
        long number = deposit(A, "k1");

        for (var body : List.of("{}", "{\"reason\": \"  \"}", "{\"reason\": \"" + "a".repeat(501) + "\"}",
                "{\"reason\": \"baris\\nbaru\"}", "{\"reason\": \"a\\u0085b\"}", "{\"reason\": \"a\\u202eb\"}")) {
            ask(accounting(A), number, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID")).andExpect(jsonPath("$.errors.reason").exists());
        }
        ask(accounting(A), number, "{").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID"));
        ask(accounting(A), "x", BODY).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID"));
        ask(accounting(A), number, "{\"reason\": \"" + "a".repeat(500) + "\"}").andExpect(status().isAccepted());
    }

    // R3, C1

    @Test
    void accountingMayAskForAnyBranchsJournalAndAClosedDates() throws Exception {
        long otherBranch = deposit(A, "k1");
        long severalBranches = postAs(teller(A), posting("k2", "002", "001", "10")).number();
        businessDate(A, DAY_2);

        asked(accounting(A), otherBranch);
        asked(accounting(A), severalBranches);
    }

    @Test
    void anUnknownJournalIsNotFound() throws Exception {
        for (long number : new long[] {99, 0, -1}) {
            ask(accounting(A), number, BODY).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
    }

    // R4

    @Test
    void aJournalIsReversedOnceAndAReversalNever() throws Exception {
        long number = deposit(A, "k1");
        long reversal = reverse(A, number);

        ask(accounting(A), number, BODY).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_REVERSED"));
        ask(accounting(A), reversal, BODY).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IS_A_REVERSAL"));
    }

    @Test
    void oneRequestAtATimeAndAnotherOnceItHasEnded() throws Exception {
        long number = deposit(A, "k1");

        long rejected = asked(accounting(A), number);
        ask(hq(A), number, BODY).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PENDING_REQUEST_EXISTS"));
        mvc.perform(post("/api/approvals/{id}/reject", rejected).header("Authorization", bearer(hq(A)))
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isOk());

        long withdrawn = asked(accounting(A), number);
        mvc.perform(post("/api/approvals/{id}/withdraw", withdrawn).header("Authorization", bearer(accounting(A))))
                .andExpect(status().isOk());

        long expired = asked(accounting(A), number);
        businessDate(A, LocalDate.of(2020, 3, 2));
        long last = asked(accounting(A), number);

        assertThat(List.of(rejected, withdrawn, expired, last)).extracting(this::statusOf)
                .containsExactly("REJECTED", "WITHDRAWN", "EXPIRED", "PENDING");
        assertThat(journals(A)).isOne();
    }

    // R5, C3

    @Test
    void accountingOfAnotherBranchMayCheck() throws Exception {
        long request = asked(hq(A), deposit(A, "k1"));

        fetch(accounting(A), "/api/approvals?list=TO_CHECK").andExpect(jsonPath("$.content[*].id").value(contains((int) request)));
        approve(accounting(A), request).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        assertThat(journals(A)).isEqualTo(2);
    }

    @Test
    void theMakerMayNotCheck() throws Exception {
        long request = asked(accounting(A), deposit(A, "k1"));

        approve(accounting(A), request).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_ALLOWED"));
        assertThat(journals(A)).isOne();
    }

    @ParameterizedTest
    @EnumSource(value = StaffRole.class, names = {"TELLER", "SUPERVISOR", "BACKOFFICE", "DPS"})
    void otherRolesNeitherSeeNorCheck(StaffRole role) throws Exception {
        long request = asked(accounting(A), deposit(A, "k1"));
        var other = staff(A, A + ".lain", "002", role);

        fetch(other, "/api/approvals").andExpect(jsonPath("$.content").value(empty()));
        approve(other, request).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_ALLOWED"));
        assertThat(journals(A)).isOne();
    }

    @Test
    void whoPostedTheJournalMayAskButNotCheck() throws Exception {
        var poster = staff(A, A + ".pembuku", "002", StaffRole.TELLER, StaffRole.ACCOUNTING);
        long first = postAs(poster, posting("k1", "002", "002", "10")).number();
        long second = postAs(poster, posting("k2", "002", "002", "10")).number();
        long byAnother = asked(accounting(A), first);

        fetch(poster, "/api/approvals?list=TO_CHECK").andExpect(jsonPath("$.content").value(empty()));
        approve(poster, byAnother).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_ALLOWED"))
                .andExpect(jsonPath("$.detail").value("An approval request may not be checked by the staff member it is about"));
        assertThat(journals(A)).isEqualTo(2);

        approve(accounting(A), asked(poster, second)).andExpect(status().isOk());
        assertThat(journals(A)).isEqualTo(3);
    }

    /** EOD posts as nobody, so a staff member who happens to have its name is not its poster. */
    @Test
    void aJournalThatEodPostedIsAboutNobody() throws Exception {
        long number = postAs(staff(A, "EOD", "002", StaffRole.TELLER), posting("k1", "002", "002", "10")).number();
        owner.transaction(t -> {
            t.dsl().execute("alter table journal disable trigger journal_append_only");
            t.dsl().execute("update journal set posted_by_kind = 'SYSTEM' where tenant_id = ?", A);
            t.dsl().execute("alter table journal enable trigger journal_append_only");
        });

        approve(staff(A, "EOD", "001", StaffRole.HQ), asked(accounting(A), number)).andExpect(status().isOk());
    }

    // R6

    @Test
    void theCheckerSeesTheWholeJournalAndTheReason() throws Exception {
        long number = postAs(teller(A), posting("k1", "002", "001", "1500000.50")).number();
        asked(accounting(A), number);

        fetch(hq(A), "/api/approvals?list=TO_CHECK")
                .andExpect(jsonPath("$.content[0].kind").value("JOURNAL_REVERSAL"))
                .andExpect(jsonPath("$.content[0].subjectId").value("1"))
                .andExpect(jsonPath("$.content[0].after.reason").value("Salah cabang"))
                .andExpect(jsonPath("$.content[0].before.number").value(1))
                .andExpect(jsonPath("$.content[0].before.businessDate").value("2020-01-03"))
                .andExpect(jsonPath("$.content[0].before.transactionType").value("TABUNGAN_CASH_DEPOSIT"))
                .andExpect(jsonPath("$.content[0].before.product").value("TABUNGAN_WADIAH"))
                .andExpect(jsonPath("$.content[0].before.reference").value("TAB-k1"))
                .andExpect(jsonPath("$.content[0].before.postedBy").value("ujra.teller"))
                .andExpect(jsonPath("$.content[0].before.postedByKind").value("STAFF"))
                .andExpect(jsonPath("$.content[0].before.lines[*].role").value(contains("CASH", "CUSTOMER_ACCOUNT", "RAK", "RAK")))
                .andExpect(jsonPath("$.content[0].before.lines[*].branchCode").value(contains("002", "001", "001", "002")))
                .andExpect(jsonPath("$.content[0].before.lines[*].side").value(contains("DEBIT", "CREDIT", "DEBIT", "CREDIT")))
                .andExpect(jsonPath("$.content[0].before.lines[0].glAccountCode").value("101.02"))
                .andExpect(jsonPath("$.content[0].before.lines[0].glAccountName").value("Kas Teller"))
                .andExpect(jsonPath("$.content[0].before.lines[0].amount").value("1500000.50"));
    }

    // R9 at the API

    @Test
    void aRefusalOfASubledgerIsAnsweredWithItsCode() throws Exception {
        long request = asked(accounting(A), deposit(A, "k1"));
        wadiahKeeper.also = j -> {
            throw new ReversalRefusedException("SALDO_KURANG", "The balance is too low");
        };

        approve(hq(A), request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SALDO_KURANG"));
        assertThat(statusOf(request)).isEqualTo("PENDING");
    }

    // R15

    @Test
    void theReversalIsAuditedUnderTheChecker() throws Exception {
        long number = deposit(A, "k1");
        long request = asked(accounting(A), number);
        businessDate(A, DAY_2);
        approve(hq(A), request).andExpect(status().isOk());

        var records = owner.fetch("select * from audit_record where tenant_id = ? order by id", A);
        assertThat(records).extracting(r -> r.get("action"), r -> r.get("username"), r -> r.get("branch_code"),
                r -> r.get("approval_request_id")).containsExactly(
                        tuple("APPROVAL_REQUEST_MADE", "ujra.akuntansi", "003", request),
                        tuple("APPROVAL_REQUEST_APPROVED", "ujra.hq", "001", request),
                        tuple("JOURNAL_REVERSED", "ujra.hq", "001", request));
        var applied = owner.fetchSingle("select subject_type, subject_id, business_date, after->>'number', after->>'reversedBy',"
                + " after->>'reason' from audit_record where action = 'JOURNAL_REVERSED'");
        assertThat(applied.intoList()).containsExactly("JOURNAL", "1", java.sql.Date.valueOf(DAY_2), "1", "2", "Salah cabang");
    }
}
