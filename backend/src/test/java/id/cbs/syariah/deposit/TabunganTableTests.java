package id.cbs.syariah.deposit;

import static id.cbs.syariah.security.TestStaff.callAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Issue #53, R3, R4, R8, R15, R17, R20: what the database itself refuses, whatever the code does. */
class TabunganTableTests extends TabunganTest {

    @BeforeEach
    void anAccountWithADepositOfAHundred() throws Exception {
        open(A, CIF);
        deposit(teller(A), ACCOUNT, "100", "k1");
    }

    /** Each statement in one transaction, as the application's own login. */
    void run(String... statements) {
        callAs(teller(A), () -> tx.execute(s -> {
            for (var statement : statements) {
                dsl.execute(statement);
            }
            return null;
        }));
    }

    static String movement(int sequence, String type, String amount, String balanceAfter, String reverses) {
        boolean reversal = type.equals("REVERSAL");
        return "insert into tabungan_movement (account_number, sequence, type, amount, balance_after, cash_branch_code, business_date,"
                + " occurred_at, made_by, journal_number, idempotency_key, reverses) values ('" + ACCOUNT + "', " + sequence + ", '" + type
                + "', " + amount + ", " + balanceAfter + ", '002', date '2020-01-03', now(), 'uji', " + (reversal ? "null" : 1000 + sequence)
                + ", " + (reversal ? "null" : "'uji-" + sequence + "'") + ", " + reverses + ")";
    }

    static String balance(String amount) {
        return "update tabungan_account set balance = " + amount + " where account_number = '" + ACCOUNT + "'";
    }

    @Test
    void aMovementWithItsBalanceIsAccepted() {
        assertThatCode(() -> run(movement(2, "CASH_WITHDRAWAL", "-100", "0", "null"), balance("0"))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "delete from dps_approval", "update dps_approval set fatwa = 'Lain'", "truncate dps_approval cascade",
        "delete from tabungan_product_version", "update tabungan_product_version set minimum_balance = 0",
        "delete from tabungan_account", "update tabungan_account set cif_number = '0000000002'",
        "update tabungan_account set product_version = 2", "update tabungan_account set branch_code = '001'",
        "update tabungan_account set opened_on = date '2020-01-01'", "update tabungan_account set tenant_id = 'ujtb'",
        "delete from tabungan_movement", "update tabungan_movement set amount = 1", "truncate tabungan_movement",
        "delete from tabungan_counter"})
    void theApplicationCannotRewriteHistory(String sql) {
        assertThatThrownBy(() -> run(sql)).rootCause().hasMessageContaining("permission denied");
    }

    @Test
    void noProductVersionExistsWithoutItsOwnDpsApproval() {
        var insert = "insert into tabungan_product_version (product_code, version, name, akad, minimum_first_deposit, minimum_balance,"
                + " dps_approval_id) values ('UJI', 2, 'Uji', '%s', 0, 0, %s)";
        assertThatThrownBy(() -> run(insert.formatted("WADIAH", "null"))).rootCause().hasMessageContaining("dps_approval_id");
        assertThatThrownBy(() -> run(insert.formatted("WADIAH", "-1"))).rootCause()
                .hasMessageContaining("tabungan_product_version_dps_approval_fkey");
        assertThatThrownBy(() -> run(insert.formatted("WADIAH", "(select dps_approval_id from tabungan_product_version)"))).rootCause()
                .hasMessageContaining("tabungan_product_version_dps_approval_key");
        // Another tenant's approval is none.
        var other = owner.fetchValue("select id from dps_approval where tenant_id = ?", B);
        assertThatThrownBy(() -> run(insert.formatted("WADIAH", other))).rootCause()
                .hasMessageContaining("tabungan_product_version_dps_approval_fkey");
        assertThatThrownBy(() -> run(insert.formatted("MUDHARABAH", "1"))).rootCause().hasMessageContaining("tabungan_product_version_akad_check");
    }

    @Test
    void noBalanceFallsBelowZero() {
        assertThatThrownBy(() -> run(balance("-0.01"))).rootCause().hasMessageContaining("tabungan_account_balance_check");
        assertThatThrownBy(() -> run(movement(2, "CASH_WITHDRAWAL", "-100.01", "-0.01", "null"))).rootCause()
                .hasMessageContaining("tabungan_movement_balance_check");
    }

    @Test
    void aBalanceChangesOnlyWithItsMovement() {
        assertThatThrownBy(() -> run(balance("101"))).rootCause().hasMessageContaining("an account balance differs from its movements");
        assertThatThrownBy(() -> run(movement(2, "CASH_DEPOSIT", "5", "105", "null"))).rootCause()
                .hasMessageContaining("an account balance differs from its movements");
        // Not even its owner can.
        assertThatThrownBy(() -> owner.execute(balance("101"))).rootCause().hasMessageContaining("an account balance differs from its movements");
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("100");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        // sequence, type, amount, balance after, reverses, what refuses it
        "3 | CASH_DEPOSIT | 5 | 105 | null | movement 3 is out of sequence",
        "1 | CASH_DEPOSIT | 5 | 105 | null | movement 1 is out of sequence",
        "2 | CASH_DEPOSIT | 5 | 106 | null | movement 2 does not follow from the balance before it",
        "2 | REVERSAL | -99 | 1 | 1 | movement 2 does not offset movement 1",
        "2 | REVERSAL | 100 | 200 | 1 | movement 2 does not offset movement 1",
        "2 | REVERSAL | -100 | 0 | 7 | movement 2 does not offset movement 7",
        "2 | REVERSAL | -100 | 0 | null | tabungan_movement_reversal_check",
        "2 | CASH_DEPOSIT | -5 | 95 | null | tabungan_movement_type_check",
        "2 | CASH_WITHDRAWAL | 5 | 105 | null | tabungan_movement_type_check",
        "2 | CASH_DEPOSIT | 0 | 100 | null | tabungan_movement_type_check"})
    void everyMovementFollowsFromTheOneBefore(int sequence, String type, String amount, String after, String reverses, String refusal) {
        assertThatThrownBy(() -> run(movement(sequence, type, amount, after, reverses), balance(after))).rootCause()
                .hasMessageContaining(refusal);
    }

    @Test
    void aMovementIsNotDatedBeforeTheLast() {
        assertThatThrownBy(() -> run(movement(2, "CASH_DEPOSIT", "5", "105", "null").replace("2020-01-03", "2020-01-02"), balance("105")))
                .rootCause().hasMessageContaining("movement 2 is dated before the one before it");
    }

    @Test
    void aMovementIsUndoneAtMostOnceAndAReversalNever() {
        run(movement(2, "REVERSAL", "-100", "0", "1"), movement(3, "CASH_DEPOSIT", "100", "100", "null"));

        assertThatThrownBy(() -> run(movement(4, "REVERSAL", "-100", "0", "1"), balance("0"))).rootCause()
                .hasMessageContaining("tabungan_movement_reverses_key");
        assertThatThrownBy(() -> run(movement(4, "REVERSAL", "100", "200", "2"), balance("200"))).rootCause()
                .hasMessageContaining("movement 4 does not offset movement 2");
    }

    @Test
    void anAccountNeedsTheAkadAndTwoPeople() {
        var account = "insert into tabungan_account (account_number, cif_number, product_code, product_version, branch_code, opened_on, balance,"
                + " akad_confirmed, maker, checker, approval_request_id, created_at) values ('%s', '0000000001', 'UJI', 1, '002',"
                + " date '2020-01-03', %s, %s, 'uji.1', '%s', 1, now())";
        assertThatThrownBy(() -> run(account.formatted(ACCOUNT_2, "0", "false", "uji.2"))).rootCause()
                .hasMessageContaining("tabungan_account_akad_confirmed_check");
        assertThatThrownBy(() -> run(account.formatted(ACCOUNT_2, "0", "true", "uji.1"))).rootCause()
                .hasMessageContaining("tabungan_account_checker_check");
        assertThatThrownBy(() -> run(account.formatted("123", "0", "true", "uji.2"))).rootCause()
                .hasMessageContaining("tabungan_account_account_number_check");
        assertThatThrownBy(() -> run(account.formatted(ACCOUNT_2, "50", "true", "uji.2"))).rootCause()
                .hasMessageContaining("an account balance differs from its movements");
        assertThatThrownBy(() -> run(account.formatted(ACCOUNT, "0", "true", "uji.2"))).rootCause().hasMessageContaining("tabungan_account_pkey");
    }
}
