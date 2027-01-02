package id.cbs.syariah.ledger;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.security.CurrentTenant;
import id.cbs.syariah.shared.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jooq.DSLContext;
import org.jooq.Param;
import org.jooq.Record;
import org.jooq.impl.DSL;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** GL balances, from the snapshots that EOD writes and the journal lines posted since. */
@Service
class JooqGlBalances implements GlBalances, DayClosing {

    /**
     * Starts from the last closed date. A failed EOD leaves a snapshot of the current date, which is
     * therefore never the starting point.
     */
    private static final String CURRENT_BALANCES = """
            with last_closed as (
                select coalesce(max(business_date), date '-infinity') as business_date
                from gl_balance_snapshot where business_date < {0}
            )
            select gl_account_code, branch_code, sum(amount) as balance
            from (
                select s.gl_account_code, s.branch_code, s.balance as amount
                from gl_balance_snapshot s
                where s.business_date = (select business_date from last_closed)
                union all
                select l.gl_account_code, l.branch_code, case l.side when 'DEBIT' then l.amount else -l.amount end
                from journal j
                join journal_line l on l.tenant_id = j.tenant_id and l.journal_number = j.number
                where j.business_date > (select business_date from last_closed)
            ) movements
            group by gl_account_code, branch_code""";

    private final DSLContext dsl;
    private final JooqJournals journals;
    private final BusinessDates businessDates;
    private final CurrentTenant currentTenant;
    private final Map<String, SubledgerTotals> subledgers = new HashMap<>();

    JooqGlBalances(DSLContext dsl, JooqJournals journals, BusinessDates businessDates, CurrentTenant currentTenant,
            List<SubledgerTotals> subledgers) {
        this.dsl = dsl;
        this.journals = journals;
        this.businessDates = businessDates;
        this.currentTenant = currentTenant;
        for (var subledger : subledgers) {
            if (this.subledgers.put(subledger.product(), subledger) != null) {
                throw new IllegalStateException("Two subledgers for the product " + subledger.product());
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<GlBalance> current() {
        currentTenant.require();
        return dsl.resultQuery(CURRENT_BALANCES + " order by gl_account_code, branch_code", date(businessDates.today()))
                .fetch(JooqGlBalances::balance);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void awaitPostings() {
        currentTenant.require();
        dsl.execute("set local lock_timeout = '10s'");
        try {
            journals.lockCounter();
        } catch (PessimisticLockingFailureException e) {
            throw new PostingsInProgressException();
        }
        dsl.execute("set local lock_timeout = 0");
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void writeSnapshot() {
        currentTenant.require();
        var today = date(businessDates.today());
        dsl.query("delete from gl_balance_snapshot where business_date = {0}", today).execute();
        dsl.query("insert into gl_balance_snapshot (business_date, gl_account_code, branch_code, balance)"
                + " select {0}, b.gl_account_code, b.branch_code, b.balance from (" + CURRENT_BALANCES + ") b", today).execute();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ControlAccountMismatch> compareControlAccounts() {
        currentTenant.require();
        var glBalances = new HashMap<String, Map<String, Money>>();
        dsl.fetch("select gl_account_code, branch_code, balance from gl_balance_snapshot where business_date = {0}",
                        date(businessDates.today()))
                .map(JooqGlBalances::balance)
                .forEach(b -> glBalances.computeIfAbsent(b.glAccountCode(), a -> new HashMap<>()).put(b.branchCode(), b.balance()));
        var controlAccounts = new TreeMap<String, String>();
        dsl.select(field("product", String.class), field("gl_account_code", String.class)).from(table("control_account"))
                .forEach(r -> controlAccounts.put(r.value1(), r.value2()));
        var products = new TreeSet<>(controlAccounts.keySet());
        products.addAll(subledgers.keySet());

        var mismatches = new ArrayList<ControlAccountMismatch>();
        for (var product : products) {
            var glAccount = controlAccounts.get(product);
            Map<String, Money> gl = glAccount == null ? Map.of() : glBalances.getOrDefault(glAccount, Map.of());
            var subledger = new HashMap<String, Money>();
            if (subledgers.containsKey(product)) {
                subledgers.get(product).totals().forEach(t -> subledger.merge(t.branchCode(), t.asBalance(), Money::plus));
            }
            var branches = new HashSet<>(gl.keySet());
            branches.addAll(subledger.keySet());
            for (var branch : new TreeSet<>(branches)) {
                var inSubledger = subledger.getOrDefault(branch, Money.ZERO);
                var inGl = gl.getOrDefault(branch, Money.ZERO);
                if (inSubledger.compareTo(inGl) != 0) {
                    mismatches.add(new ControlAccountMismatch(product, branch, glAccount, inSubledger, inGl));
                }
            }
        }
        return mismatches;
    }

    private static Param<LocalDate> date(LocalDate date) {
        return DSL.val(date);
    }

    private static GlBalance balance(Record r) {
        return new GlBalance(r.get("gl_account_code", String.class), r.get("branch_code", String.class),
                new Money(r.get("balance", BigDecimal.class)));
    }
}
