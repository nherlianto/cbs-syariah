package id.cbs.syariah.deposit;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.ResultActions;

/** Issue #53, R22: what staff see of a customer's accounts. */
class TabunganInquiryIntegrationTests extends TabunganTest {

    ResultActions view(String query) throws Exception {
        return fetch(teller(A), "/api/tabungan/" + ACCOUNT + query);
    }

    @Test
    void aCustomersAccountsAreListedWithTheirBalances() throws Exception {
        fetch(teller(A), "/api/tabungan?cifNumber=" + CIF).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        open(A, CIF);
        open(A, HIGH);
        open(A, CIF);
        deposit(teller(A), ACCOUNT, "1500.50", "k1");

        fetch(teller(A), "/api/tabungan?cifNumber=" + CIF).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].accountNumber").value(contains(ACCOUNT, "000000000034")))
                .andExpect(jsonPath("$[*].balance").value(contains("1500.50", "0.00")))
                .andExpect(jsonPath("$[0].productName").value("Tabungan Uji"))
                .andExpect(jsonPath("$[0].branchCode").value("002"))
                .andExpect(jsonPath("$[0].openedOn").value("2020-01-03"));
    }

    @Test
    void anAccountShowsItsTermsBalanceAndMovementsNewestFirst() throws Exception {
        open(A, CIF);
        long journal = deposit(teller(A), ACCOUNT, "1000", "k1").journalNumber();
        withdraw(teller(A), ACCOUNT, "0.50", "k2");
        deposit(teller(A), ACCOUNT, "600", "k3");
        approve(hq2(A), askedToReverse(A, journal)).andExpect(status().isOk());

        view("").andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumber").value(ACCOUNT))
                .andExpect(jsonPath("$.cifNumber").value(CIF))
                .andExpect(jsonPath("$.customerName").value("Nasabah Uji 1"))
                .andExpect(jsonPath("$.branchCode").value("002"))
                .andExpect(jsonPath("$.balance").value("599.50"))
                .andExpect(jsonPath("$.product.code").value("UJI"))
                .andExpect(jsonPath("$.product.name").value("Tabungan Uji"))
                .andExpect(jsonPath("$.product.akad").value("WADIAH"))
                .andExpect(jsonPath("$.product.fatwa").value("Fatwa Uji"))
                .andExpect(jsonPath("$.product.minimumBalance").value("20.00"))
                .andExpect(jsonPath("$.movements.totalElements").value(4))
                .andExpect(jsonPath("$.movements.content[*].sequence").value(contains(4, 3, 2, 1)))
                .andExpect(jsonPath("$.movements.content[*].type").value(contains("REVERSAL", "CASH_DEPOSIT", "CASH_WITHDRAWAL", "CASH_DEPOSIT")))
                .andExpect(jsonPath("$.movements.content[*].amount").value(contains("-1000.00", "600.00", "-0.50", "1000.00")))
                .andExpect(jsonPath("$.movements.content[*].balanceAfter").value(contains("599.50", "1599.50", "999.50", "1000.00")))
                .andExpect(jsonPath("$.movements.content[0].reverses").value(1))
                .andExpect(jsonPath("$.movements.content[3].journalNumber").value((int) journal))
                .andExpect(jsonPath("$.movements.content[3].madeBy").value("ujta.teller"))
                .andExpect(jsonPath("$.movements.content[3].cashBranchCode").value("002"));
    }

    @Test
    void movementsComeInPagesAndByBusinessDate() throws Exception {
        open(A, CIF);
        deposit(teller(A), ACCOUNT, "100", "k1");
        businessDate(A, DAY_2);
        deposit(teller(A), ACCOUNT, "1", "k2");
        deposit(teller(A), ACCOUNT, "2", "k3");
        businessDate(A, DAY_3);
        deposit(teller(A), ACCOUNT, "3", "k4");

        view("").andExpect(jsonPath("$.movements.size").value(20));
        view("?size=3").andExpect(jsonPath("$.movements.content[*].sequence").value(contains(4, 3, 2)))
                .andExpect(jsonPath("$.movements.totalElements").value(4));
        view("?size=3&page=1").andExpect(jsonPath("$.movements.content[*].sequence").value(contains(1)))
                .andExpect(jsonPath("$.movements.page").value(1)).andExpect(jsonPath("$.movements.size").value(3));
        view("?from=2020-01-06&to=2020-01-06").andExpect(jsonPath("$.movements.content[*].sequence").value(contains(3, 2)))
                .andExpect(jsonPath("$.movements.totalElements").value(2))
                // The balance is today's, whatever the range.
                .andExpect(jsonPath("$.balance").value("106.00"));
        view("?from=2020-01-06").andExpect(jsonPath("$.movements.content[*].sequence").value(contains(4, 3, 2)));
        view("?to=2020-01-03").andExpect(jsonPath("$.movements.content[*].sequence").value(contains(1)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "/api/tabungan/12345 | accountNumber", "/api/tabungan/00000000001a | accountNumber", "/api/tabungan/000000000018?size=101 | size",
        "/api/tabungan/000000000018?size=0 | size", "/api/tabungan/000000000018?page=-1 | page",
        "/api/tabungan/000000000018?from=2020-01-07&to=2020-01-06 | from", "/api/tabungan/000000000018?to=-0001-01-01 | to",
        "/api/tabungan?cifNumber=12 | cifNumber"})
    void badParametersAreNamed(String path, String field) throws Exception {
        open(A, CIF);

        fetch(teller(A), path).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID"))
                .andExpect(jsonPath("$.errors." + field).exists());
    }

    @Test
    void whatCannotBeReadAtAllIsRefusedToo() throws Exception {
        fetch(teller(A), "/api/tabungan").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID"));
        view("?from=kemarin").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID"))
                .andExpect(content().string(not(containsString("SELECT"))));
    }
}
