package id.cbs.syariah.ledger;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;

import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** Arranges postings and day closings of one tenant, with the synthetic chart of accounts. */
@SpringBootTest
abstract class GlBalancesTest {

    static final String TENANT = "ujlg";
    static final LocalDate DAY_1 = LocalDate.of(2020, 1, 3);
    static final LocalDate DAY_2 = LocalDate.of(2020, 1, 6);
    static final LocalDate DAY_3 = LocalDate.of(2020, 1, 7);
    static final StaffUser TELLER = staff(TENANT, "ujlg.teller", "002", StaffRole.TELLER);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    Ledger ledger;

    @Autowired
    GlBalances balances;

    @Autowired
    DayClosing dayClosing;

    @Autowired
    ClosingDay closingDay;

    @Autowired
    JooqJournals journals;

    @Autowired
    BusinessDates businessDates;

    @Autowired
    CurrentTenant currentTenant;

    @Autowired
    DSLContext dsl;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void setUp() {
        LedgerTestData.reset(TENANT);
        LedgerTestData.tenant(TENANT, DAY_1);
    }

    @AfterEach
    void cleanUp() {
        LedgerTestData.reset(TENANT);
    }

    <T> T inTransaction(Supplier<T> work) {
        return callAs(TELLER, () -> tx.execute(s -> work.get()));
    }

    void post(TransactionType type, String key, String cashBranch, String accountBranch, String rupiah) {
        inTransaction(() -> ledger.post(new Posting(type, "TABUNGAN_WADIAH", key, "TAB-" + key,
                List.of(new PostingAmount("CASH", cashBranch, Money.of(rupiah)),
                        new PostingAmount("CUSTOMER_ACCOUNT", accountBranch, Money.of(rupiah))))));
    }

    void deposit(String key, String branch, String rupiah) {
        post(TransactionType.TABUNGAN_CASH_DEPOSIT, key, branch, branch, rupiah);
    }

    void writeSnapshot() {
        inTransaction(() -> {
            dayClosing.writeSnapshot();
            return null;
        });
    }

    void closeAndOpen(LocalDate next) {
        writeSnapshot();
        inTransaction(() -> {
            closingDay.advance(next);
            return null;
        });
    }

    /** As "account branch" to balance. */
    Map<String, String> current() {
        return callAs(TELLER, balances::current).stream()
                .collect(Collectors.toMap(b -> b.glAccountCode() + " " + b.branchCode(), b -> b.balance().amount().toPlainString()));
    }

    Map<String, String> snapshot(LocalDate date) {
        return owner.fetch("select gl_account_code || ' ' || branch_code, balance from gl_balance_snapshot"
                + " where tenant_id = ? and business_date = ?", TENANT, date)
                .intoMap(r -> r.get(0, String.class), r -> r.get(1, BigDecimal.class).toPlainString());
    }
}
