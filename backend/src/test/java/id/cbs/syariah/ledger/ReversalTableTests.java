package id.cbs.syariah.ledger;

import static id.cbs.syariah.security.TestStaff.callAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.function.Consumer;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

/** Issue #20, R8 and R10: what the database refuses by itself, from the application and from the tables' owner. */
class ReversalTableTests extends ReversalTest {

    static final String HEAD = "insert into journal (tenant_id, number, business_date, posted_at, transaction_type, product,"
            + " template_version, idempotency_key, reference, posted_by, line_count, reverses)"
            + " select tenant_id, %1$s, business_date, posted_at, transaction_type, product, template_version, %2$s, reference,"
            + " posted_by, line_count, %3$s from journal where tenant_id = 'ujra' and number = 1";
    static final String LINES = "insert into journal_line (tenant_id, journal_number, line_number, role, gl_account_code, branch_code,"
            + " side, amount, added_by_ledger) select tenant_id, %1$s, line_number, role, gl_account_code, branch_code,"
            + " case side when 'DEBIT' then 'CREDIT' else 'DEBIT' end, amount, added_by_ledger"
            + " from journal_line where tenant_id = 'ujra' and journal_number = 1";

    static String head(int number, String key, String reverses) {
        return HEAD.formatted(number, "'" + key + "'", reverses);
    }

    static String lines(int number) {
        return LINES.formatted(number);
    }

    /** Runs the statements in one transaction, once as the application and once as the owner; neither may commit them. */
    void assertRefused(String message, String... statements) {
        Consumer<DSLContext> run = sql -> List.of(statements).forEach(sql::execute);
        assertThatThrownBy(() -> callAs(hq(A), () -> tx.execute(s -> {
            run.accept(dsl);
            return null;
        }))).as("application").hasStackTraceContaining(message);
        assertThatThrownBy(() -> owner.transaction(t -> run.accept(t.dsl()))).as("owner").hasStackTraceContaining(message);
    }

    @Test
    void anExactReversalIsAccepted() {
        postAs(teller(A), posting("k1", "002", "001", "10"));

        assertThatCode(() -> owner.transaction(t -> {
            t.dsl().execute(head(2, "REVERSAL:1", "1"));
            t.dsl().execute(lines(2));
        })).doesNotThrowAnyException();
    }

    @Test
    void aSecondReversalAndTheReversalOfAReversalAreRefused() throws Exception {
        reverse(A, deposit(A, "k1"));

        assertRefused("journal_reverses_key", head(3, "REVERSAL:lagi", "1"), lines(3));
        assertRefused("journal 2 is a reversal", head(3, "REVERSAL:2", "2"), lines(3));
        assertRefused("journal 9 does not exist", head(10, "REVERSAL:9", "9"), lines(10));
        assertRefused("journal 3 does not exist", head(3, "REVERSAL:3", "3"), lines(3));
    }

    @Test
    void aReversalMustOffsetEveryLineOfItsOriginal() {
        postAs(teller(A), posting("k1", "002", "001", "10"));
        var head = head(2, "REVERSAL:1", "1");
        var offset = "journal 2 does not offset journal 1";

        // Balanced in every branch, so that only the comparison with the original can refuse them.
        assertRefused(offset, head, lines(2).replace("case side when 'DEBIT' then 'CREDIT' else 'DEBIT' end", "side"));
        assertRefused(offset, head, lines(2).replace("amount, added_by_ledger from", "amount + 1, added_by_ledger from"));
        assertRefused(offset, head, lines(2).replace("line_number, role, gl_account_code, branch_code, case",
                "line_number, role, '590.01', branch_code, case"));
        assertRefused(offset, head, lines(2).replace("line_number, role, gl_account_code, branch_code, case",
                "line_number, role, gl_account_code, '003', case"));
        assertRefused(offset, head, lines(2).replace("line_number, role, gl_account_code, branch_code, case",
                "line_number, 'UJI', gl_account_code, branch_code, case"));
        assertRefused(offset, head, lines(2).replace("amount, added_by_ledger from", "amount, false from"));
        assertRefused(offset, head, lines(2).replace("select tenant_id, 2, line_number,", "select tenant_id, 2, 5 - line_number,"));
        assertRefused("journal 2 must have exactly its 4 lines", head, lines(2) + " and branch_code = '001'");
        assertRefused("journal 2 must have exactly its 4 lines", head);
    }

    @Test
    void aReversalKeepsWhatTheOriginalWasFor() {
        deposit(A, "k1");
        owner.execute("insert into journal_template (tenant_id, transaction_type, product, version, effective_from)"
                + " values (?, 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 2, date '2021-01-01')", A);

        for (var changed : List.of(
                head(2, "REVERSAL:1", "1").replace("product, template_version, 'R", "product, 2, 'R"),
                head(2, "REVERSAL:1", "1").replace("posted_by, line_count, 1 from", "posted_by, line_count + 1, 1 from"),
                head(2, "REVERSAL:1", "1").replace("template_version, 'REVERSAL:1', reference", "template_version, 'REVERSAL:1', 'lain'"),
                head(2, "REVERSAL:1", "1").replace("posted_at, transaction_type, product, template_version, 'R",
                        "posted_at, transaction_type, 'TABUNGAN_MUDHARABAH', template_version, 'R"),
                head(2, "REVERSAL:1", "1").replace("posted_at, transaction_type, product, template_version, 'R",
                        "posted_at, 'TABUNGAN_CASH_WITHDRAWAL', product, template_version, 'R"))) {
            assertRefused("journal 2 does not match journal 1", changed, lines(2));
        }
    }

    @Test
    void onlyAReversalHasAReversalsKey() {
        deposit(A, "k1");

        assertRefused("journal_reversal_idempotency_key_check", head(2, "REVERSAL:1", "null"), lines(2));
        assertRefused("journal_reversal_idempotency_key_check", head(2, "k2", "1"), lines(2));
    }

    @Test
    void theLinkCannotBeChangedAfterwards() {
        deposit(A, "k1");
        deposit(A, "k2");

        var update = "update journal set reverses = 1, idempotency_key = 'REVERSAL:1' where number = 2";
        assertThatThrownBy(() -> callAs(hq(A), () -> tx.execute(s -> dsl.execute(update))))
                .hasStackTraceContaining("permission denied for table journal");
        assertThatThrownBy(() -> owner.execute(update)).hasStackTraceContaining("journal is append-only: UPDATE is not allowed");
        assertThat(journal(A, 2).get("reverses")).isNull();
    }
}
