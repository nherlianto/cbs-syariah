package id.cbs.syariah.deposit;

import static id.cbs.syariah.security.TestStaff.callAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.deposit.MovementRefusedException.Code;
import id.cbs.syariah.ledger.BranchTotal;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.shared.Money;
import id.cbs.syariah.shariagovernance.DpsApproval;
import id.cbs.syariah.shariagovernance.DpsApprovals;
import id.cbs.syariah.shariagovernance.NewDpsApproval;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Issue #53, R27: nothing of one tenant reaches another. */
class TabunganTenantTests extends TabunganTest {

    @Autowired
    WadiahSubledger subledger;

    @Autowired
    DpsApprovals dpsApprovals;

    @Autowired
    Products products;

    @Test
    void theOtherTenantCannotSeeMoveApproveOrUndo() throws Exception {
        long request = id(send(teller(A), "/api/tabungan", opening(CIF, "UJI")));
        for (var outsider : List.of(supervisor(B), hq(B))) {
            approve(outsider, request).andExpect(status().isNotFound());
        }
        approve(supervisor(A), request).andExpect(status().isOk());
        long journal = deposit(teller(A), ACCOUNT, "100", "k1").journalNumber();

        fetch(hq(B), "/api/tabungan/" + ACCOUNT).andExpect(status().isNotFound());
        fetch(hq(B), "/api/tabungan?cifNumber=" + OTHER).andExpect(status().isNotFound());
        send(teller(B), "/api/tabungan", opening(HIGH, "UJI")).andExpect(status().isNotFound());
        assertThatThrownBy(() -> deposit(teller(B), ACCOUNT, "100", "k2")).isInstanceOfSatisfying(MovementRefusedException.class,
                e -> assertThat(e.code()).isEqualTo(Code.ACCOUNT_NOT_FOUND));
        send(hq(B), "/api/journals/" + journal + "/reversals", "{\"reason\": \"Salah catat\"}").andExpect(status().isNotFound());

        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("100");
        assertThat(count("tabungan_movement", A)).isOne();
    }

    @Test
    void aProductRequestIsInvisibleToTheOtherTenantsDps() throws Exception {
        long request = id(send(hq(A), "/api/tabungan/products", ProductApiIntegrationTests.json(ProductApiIntegrationTests.product("HANYAA"))));

        approve(dps(B), request).andExpect(status().isNotFound());
        approve(dps(A), request).andExpect(status().isOk());

        fetch(hq(B), "/api/tabungan/products").andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].code").value("UJI"));
    }

    @Test
    void bothTenantsHaveTheSameNumbersAndKeysAndEachReachesItsOwn() throws Exception {
        assertThat(open(A, CIF)).isEqualTo(ACCOUNT);
        assertThat(open(B, CIF)).isEqualTo(ACCOUNT);

        long a = deposit(teller(A), ACCOUNT, "100", "k1").journalNumber();
        long b = deposit(teller(B), ACCOUNT, "700", "k1").journalNumber();
        assertThat(a).isEqualTo(b);

        fetch(teller(A), "/api/tabungan/" + ACCOUNT).andExpect(jsonPath("$.balance").value("100.00"));
        fetch(teller(B), "/api/tabungan/" + ACCOUNT).andExpect(jsonPath("$.balance").value("700.00"));
        approve(hq2(B), askedToReverse(B, b)).andExpect(status().isOk());
        assertThat(balance(A, ACCOUNT)).isEqualByComparingTo("100");
        assertThat(balance(B, ACCOUNT)).isEqualByComparingTo("0");
        List<BranchTotal> totals = callAs(hq(A), () -> tx.execute(s -> subledger.totals()));
        assertThat(totals).singleElement()
                .satisfies(t -> assertThat(t.total()).isEqualTo(Money.of(100)));
    }

    @Test
    void withoutATenantEveryCallFails() {
        var movement = new CashMovement(ACCOUNT, Money.of(100), "002", "k1");
        List<Runnable> calls = List.of(() -> cash.deposit(movement), () -> cash.withdraw(movement), () -> subledger.totals(),
                () -> products.inForce(), () -> dpsApprovals.find(1),
                () -> dpsApprovals.record(new NewDpsApproval("UJI", "1", "Fatwa", "Opini", DAY_1, 1), dps(A)),
                () -> subledger.undo(null));
        for (var call : calls) {
            assertThatThrownBy(() -> tx.execute(s -> {
                call.run();
                return null;
            })).isInstanceOf(IllegalStateException.class).hasMessage("The transaction has no tenant");
        }
    }

    /** R3: whatever the caller checked, only a member of the tenant's own DPS is recorded. */
    @Test
    void aDpsApprovalIsRecordedOnlyForADpsMemberOfTheTenant() {
        var approval = new NewDpsApproval("UJI", "1", "Fatwa", "Opini", DAY_1, 1);
        assertThatThrownBy(() -> callAs(hq(A), () -> tx.execute(s -> dpsApprovals.record(approval, hq(A)))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Only a DPS member");
        assertThatThrownBy(() -> callAs(hq(A), () -> tx.execute(s -> dpsApprovals.record(approval, dps(B))))).isInstanceOf(IllegalStateException.class);
        assertThat(count("dps_approval", A)).isOne();

        long id = callAs(dps(A), () -> tx.execute(s -> dpsApprovals.record(approval, dps(A))));
        Optional<DpsApproval> own = callAs(dps(A), () -> tx.execute(s -> dpsApprovals.find(id)));
        Optional<DpsApproval> others = callAs(dps(B), () -> tx.execute(s -> dpsApprovals.find(id)));
        assertThat(own).isPresent();
        assertThat(others).isEmpty();
    }
}
