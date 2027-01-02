package id.cbs.syariah.ledger;

import static id.cbs.syariah.security.TestStaff.callAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Issue #20, R17: one tenant's reversals are out of another's reach. */
class ReversalTenantTests extends ReversalTest {

    @Autowired
    ReversalRequests requests;

    @Test
    void anotherTenantsJournalIsNotFound() throws Exception {
        deposit(A, "k1");

        ask(accounting(B), 1, BODY).andExpect(status().isNotFound());
        ask(hq(B), 1, BODY).andExpect(status().isNotFound());
        assertThatThrownBy(() -> callAs(hq(B), () -> requests.request(1, "uji", hq(B)))).isInstanceOf(JournalNotFoundException.class);
    }

    @Test
    void anotherTenantNeitherSeesNorApprovesTheRequest() throws Exception {
        long request = asked(accounting(A), deposit(A, "k1"));

        fetch(hq(B), "/api/approvals").andExpect(jsonPath("$.content").value(empty()));
        approve(hq(B), request).andExpect(status().isNotFound());
        approve(accounting(B), request).andExpect(status().isNotFound());
        assertThat(journals(A)).isOne();
        assertThat(statusOf(request)).isEqualTo("PENDING");
    }

    @Test
    void theSameNumberInTwoTenantsReversesOnlyItsOwn() throws Exception {
        deposit(A, "k1");
        postAs(teller(B), posting("k1", "001", "001", "7"));

        assertThat(reverse(B, 1)).isEqualTo(2);

        assertThat(journals(A)).isOne();
        assertThat(lines(B, 2).getValues("amount", java.math.BigDecimal.class)).containsOnly(new java.math.BigDecimal("7.00"));
        assertThat(notes(A)).isZero();
        assertThat(notes(B)).isEqualTo(2);
        fetch(hq(A), "/api/journals/1").andExpect(jsonPath("$.reversedBy").isEmpty());
        // A's journal 1 can still be reversed, under the same number and key as B's.
        assertThat(reverse(A, 1)).isEqualTo(2);
    }

    @Test
    void anotherTenantsJournalCannotBeLinkedInTheDatabase() {
        deposit(A, "k1");

        assertThatThrownBy(() -> callAs(hq(B), () -> tx.execute(s -> dsl.execute("insert into journal (number, business_date, posted_at,"
                + " transaction_type, product, template_version, idempotency_key, reference, posted_by, line_count, reverses)"
                + " values (2, date '2020-01-03', now(), 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, 'REVERSAL:1', 'TAB-k1', 'x', 2, 1)"))))
                .hasStackTraceContaining("journal 1 does not exist");
    }

    @Test
    void withoutATenantAskingFails() {
        assertThatThrownBy(() -> requests.request(1, "uji", hq(A)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no tenant");
    }
}
