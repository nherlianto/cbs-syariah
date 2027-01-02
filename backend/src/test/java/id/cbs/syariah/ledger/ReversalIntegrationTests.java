package id.cbs.syariah.ledger;

import static id.cbs.syariah.security.TestStaff.callAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;

/** Issue #20, R7 to R13: what an approval posts, and what it leaves alone. */
class ReversalIntegrationTests extends ReversalTest {

    @Autowired
    Reversals reversals;

    // R7

    @Test
    void theReversalIsPostedOnTheDateOfApprovalUnderTheChecker() throws Exception {
        long number = deposit(A, "k1");
        long request = asked(accounting(A), number);
        deposit(A, "k2");
        businessDate(A, DAY_2);

        approve(hq(A), request).andExpect(status().isOk());

        var reversal = journal(A, 3);
        assertThat(reversal.get("reverses")).isEqualTo(number);
        assertThat(reversal.get("business_date", LocalDate.class)).isEqualTo(DAY_2);
        assertThat(reversal.get("posted_by")).isEqualTo("ujra.hq");
        assertThat(reversal.get("posted_by_kind")).isEqualTo("STAFF");
        assertThat(reversal.get("reference")).isEqualTo("TAB-k1");
        assertThat(reversal.get("transaction_type")).isEqualTo("TABUNGAN_CASH_DEPOSIT");
        assertThat(deposit(A, "k3")).as("the next number").isEqualTo(4);
    }

    /** The audit record is written after the journal, so refusing it fails the approval after the insert. */
    @Test
    void aFailureAfterTheInsertLeavesNothing() throws Exception {
        long request = asked(accounting(A), deposit(A, "k1"));
        owner.execute("alter table audit_record add constraint uji_reversal_refused check (action <> 'JOURNAL_REVERSED')");
        try {
            assertThatThrownBy(() -> approve(hq(A), request)).hasStackTraceContaining("uji_reversal_refused");
        } finally {
            owner.execute("alter table audit_record drop constraint uji_reversal_refused");
        }

        assertThat(wadiahKeeper.asked).hasSize(1);
        assertThat(journals(A)).isOne();
        assertThat(notes(A)).isZero();
        assertThat(statusOf(request)).isEqualTo("PENDING");
        assertThat(deposit(A, "k2")).as("the number was given back").isEqualTo(2);
    }

    // R8

    @Test
    void everyLineIsOffsetInPlace() throws Exception {
        long number = postAs(teller(A), posting("k1", "002", "001", "1500.50")).number();

        long reversal = reverse(A, number);

        var amount = new BigDecimal("1500.50");
        assertThat(lines(A, reversal)).extracting(r -> r.get("line_number"), r -> r.get("role"), r -> r.get("gl_account_code"),
                r -> r.get("branch_code"), r -> r.get("side"), r -> r.get("amount"), r -> r.get("added_by_ledger")).containsExactly(
                        tuple(1, "CASH", "101.02", "002", "CREDIT", amount, false),
                        tuple(2, "CUSTOMER_ACCOUNT", "210.01", "001", "DEBIT", amount, false),
                        tuple(3, "RAK", "190.01", "001", "CREDIT", amount, true),
                        tuple(4, "RAK", "190.01", "002", "DEBIT", amount, true));
    }

    @Test
    void theOriginalsAccountsAreUsedEvenWhenTheConfigurationHasChanged() throws Exception {
        long number = postAs(teller(A), posting("k1", "002", "001", "10")).number();
        owner.execute("insert into gl_account (tenant_id, code, name) values (?, 'UJI', 'Uji')", A);
        owner.execute("update gl_account set purpose = null where tenant_id = ? and code = '190.01'", A);
        owner.execute("update gl_account set purpose = 'RAK' where tenant_id = ? and code = 'UJI'", A);
        owner.execute("insert into journal_template (tenant_id, transaction_type, product, version, effective_from)"
                + " values (?, 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 2, date '2020-01-01')", A);
        owner.execute("insert into journal_template_line (tenant_id, transaction_type, product, version, role, side, gl_account_code)"
                + " values (?, 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 2, 'CASH', 'DEBIT', 'UJI')", A);

        long reversal = reverse(A, number);

        assertThat(lines(A, reversal).getValues("gl_account_code", String.class)).containsExactly("101.02", "210.01", "190.01", "190.01");
        assertThat(journal(A, reversal).get("template_version")).isEqualTo(1);
    }

    // R9, C2

    @Test
    void everySubledgerUndoesItsPartWithTheReversal() throws Exception {
        long number = deposit(A, "k1");
        long request = asked(accounting(A), number);
        businessDate(A, DAY_2);
        approve(hq(A), request).andExpect(status().isOk());

        assertThat(wadiahKeeper.asked).containsExactly(new ReversedJournal(number, "TAB-k1", DAY_2));
        assertThat(tellerKeeper.asked).containsExactly(new ReversedJournal(number, "TAB-k1", DAY_2));
        assertThat(notes(A)).isEqualTo(2);
    }

    @Test
    void oneRefusalUndoesEverything() throws Exception {
        long request = asked(accounting(A), deposit(A, "k1"));
        // Asked last, so that the other one has made its change by then.
        wadiahKeeper.also = j -> {
            throw new ReversalRefusedException("SALDO_KURANG", "The balance is too low");
        };

        approve(hq(A), request).andExpect(status().isConflict());

        assertThat(tellerKeeper.asked).hasSize(1);
        assertThat(notes(A)).isZero();
        assertThat(journals(A)).isOne();

        wadiahKeeper.also = j -> {};
        approve(hq(A), request).andExpect(status().isOk());
        assertThat(journals(A)).isEqualTo(2);
    }

    // R10

    @Test
    void ofTwoAttemptsAtOnceOnlyOneReverses() throws Exception {
        long number = deposit(A, "k1");
        try (var pool = Executors.newFixedThreadPool(2)) {
            // Both have checked the journal and wait for the counter before either can post.
            List<Future<Object>> attempts = owner.transactionResult(hold -> {
                hold.dsl().execute("select 1 from journal_counter where tenant_id = ? for update", A);
                var started = List.of(pool.submit(() -> attempt(number)), pool.submit(() -> attempt(number)));
                await().atMost(Duration.ofSeconds(8)).pollInterval(Duration.ofMillis(25)).until(() -> waiting() == 2);
                return started;
            });
            var results = List.of(attempts.get(0).get(10, TimeUnit.SECONDS), attempts.get(1).get(10, TimeUnit.SECONDS));

            assertThat(results).filteredOn(r -> r instanceof Reversals.PostedReversal).hasSize(1);
            assertThat(results).filteredOn(r -> r instanceof ReversalConflictException e
                    && e.reason() == ReversalConflictException.Reason.ALREADY_REVERSED).hasSize(1);
        }
        assertThat(journals(A)).isEqualTo(2);
    }

    @Test
    void whatAskingChecksIsCheckedAgainWhenReversing() throws Exception {
        long number = deposit(A, "k1");
        long reversal = reverse(A, number);

        assertThat(attempt(reversal)).isInstanceOfSatisfying(ReversalConflictException.class,
                e -> assertThat(e.reason()).isEqualTo(ReversalConflictException.Reason.IS_A_REVERSAL));
        assertThat(attempt(number)).isInstanceOfSatisfying(ReversalConflictException.class,
                e -> assertThat(e.reason()).isEqualTo(ReversalConflictException.Reason.ALREADY_REVERSED));
    }

    /** Someone asks while the earlier request is being approved, and has already found the journal not reversed. */
    @Test
    void askingWhileTheJournalIsBeingReversedLeavesNoRequest() throws Exception {
        long number = deposit(A, "k1");
        long request = asked(accounting(A), number);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var second = owner.transactionResult(approval -> {
                approval.dsl().execute("select 1 from approval_request where id = ? for update", request);
                var asking = pool.submit(() -> ask(hq(A), number, BODY));
                await().atMost(Duration.ofSeconds(8)).pollInterval(Duration.ofMillis(25)).until(() -> waiting() == 1);
                approval.dsl().execute(ReversalTableTests.head(2, "REVERSAL:1", "1"));
                approval.dsl().execute(ReversalTableTests.lines(2));
                approval.dsl().execute("update approval_request set status = 'APPROVED', decided_by = 'ujra.hq', decided_at = now()"
                        + " where id = ?", request);
                return asking;
            });
            second.get(10, TimeUnit.SECONDS).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_REVERSED"));
        }
        assertThat(owner.fetchValue("select count(*) from approval_request where tenant_id = ?", A)).isEqualTo(1L);
    }

    private Object attempt(long number) {
        // The keepers' notes would block the second attempt before it came to the counter.
        try {
            return callAs(hq(A), () -> tx.execute(s -> new Reversals(check, journalRows, closingDay, currentTenant, clock,
                    List.of(), List.of()).reverse(number, "ujra.hq")));
        } catch (ReversalConflictException e) {
            return e;
        }
    }

    private long waiting() {
        return (Long) owner.fetchValue("select count(*) from pg_stat_activity where wait_event_type = 'Lock'");
    }

    @Autowired
    ReversalCheck check;

    @Autowired
    JooqJournals journalRows;

    @Autowired
    id.cbs.syariah.businessdate.ClosingDay closingDay;

    @Autowired
    id.cbs.syariah.security.CurrentTenant currentTenant;

    @Autowired
    java.time.Clock clock;

    // R11

    @Test
    void theOriginalStaysAsItWas() throws Exception {
        long number = postAs(teller(A), posting("k1", "002", "001", "10")).number();
        var journal = journal(A, number);
        var lines = lines(A, number);

        reverse(A, number);

        assertThat(journal(A, number)).isEqualTo(journal);
        assertThat(lines(A, number)).isEqualTo(lines);
    }

    // R12: see also PostingsHeldIntegrationTests in eod

    @Test
    void aDateThatMovesWhileTheReversalWaitsHoldsIt() throws Exception {
        long request = asked(accounting(A), deposit(A, "k1"));
        wadiahKeeper.also = j -> businessDate(A, DAY_2);

        approve(hq(A), request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("POSTINGS_HELD"));

        assertThat(statusOf(request)).isEqualTo("PENDING");
        assertThat(journals(A)).isOne();
        assertThat(notes(A)).isZero();
    }

    // R13

    @Test
    void theOriginalsKeyStaysUsedAndTheCorrectEntryTakesANewOne() throws Exception {
        long number = deposit(A, "k1");
        reverse(A, number);

        assertThat(postAs(teller(A), posting("k1", "002", "002", "1500.50"))).isEqualTo(new PostedJournal(number, true));
        assertThat(journals(A)).isEqualTo(2);
        assertThat(postAs(teller(A), posting("k1-benar", "001", "001", "1500.50"))).isEqualTo(new PostedJournal(3, false));
    }

    @Test
    void aReversalNeedsATransactionAndATenant() {
        assertThatThrownBy(() -> reversals.reverse(1, "ujra.hq")).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> tx.execute(s -> reversals.reverse(1, "ujra.hq")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");
    }
}
