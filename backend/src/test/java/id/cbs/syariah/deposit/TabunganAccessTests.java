package id.cbs.syariah.deposit;

import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import id.cbs.syariah.security.StaffRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;

/** Issue #53, R5, R21: which roles and branches reach accounts. */
class TabunganAccessTests extends TabunganTest {

    @BeforeEach
    void anAccount() throws Exception {
        open(A, CIF);
    }

    @ParameterizedTest
    @CsvSource({
        // role, asking to open, looking from the account's branch, looking from another, the list of products
        "TELLER, 202, 200, 404, 200",
        "BACKOFFICE, 202, 200, 404, 200",
        "SUPERVISOR, 403, 200, 404, 200",
        "HQ, 403, 200, 200, 200",
        "ACCOUNTING, 403, 403, 403, 403",
        "DPS, 403, 403, 403, 200"})
    void eachRoleReachesOnlyItsPart(StaffRole role, int opening, int own, int other, int products) throws Exception {
        var here = staff(A, "ujta.sini", "002", role);
        var elsewhere = staff(A, "ujta.sana", "001", role);

        send(here, "/api/tabungan", opening(HIGH, "UJI")).andExpect(status().is(opening));
        for (var path : new String[] {"/api/tabungan?cifNumber=" + CIF, "/api/tabungan/" + ACCOUNT}) {
            fetch(here, path).andExpect(status().is(own));
            fetch(elsewhere, path).andExpect(status().is(other));
        }
        fetch(here, "/api/tabungan/products").andExpect(status().is(products));
    }

    @Test
    void aRefusedRoleNeverSeesValidationDetails() throws Exception {
        send(supervisor(A), "/api/tabungan", "{}").andExpect(status().isForbidden());
        fetch(dps(A), "/api/tabungan/abc").andExpect(status().isForbidden());
        fetch(dps(A), "/api/tabungan").andExpect(status().isForbidden());
    }

    @Test
    void anAccountOfAnotherBranchLooksLikeNone() throws Exception {
        var teller = staff(A, "ujta.sana", "001", StaffRole.TELLER);
        for (var pair : new String[][] {{"/api/tabungan/" + ACCOUNT, "/api/tabungan/" + ACCOUNT_2},
                {"/api/tabungan?cifNumber=" + CIF, "/api/tabungan?cifNumber=0000000099"}}) {
            var foreign = fetch(teller, pair[0]).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
            var none = fetch(teller, pair[1]).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
            assertThat(foreign.replace(ACCOUNT, "")).isEqualTo(none.replace(ACCOUNT_2, ""));
        }
    }

    @Test
    void aPlatformOperatorReachesNothing() throws Exception {
        var operator = TOKENS.platformOperatorBearer("platform.op1");
        for (var path : new String[] {"/api/tabungan?cifNumber=" + CIF, "/api/tabungan/" + ACCOUNT, "/api/tabungan/products"}) {
            mvc.perform(get(path).header("Authorization", operator)).andExpect(status().isForbidden());
        }
        for (var path : new String[] {"/api/tabungan", "/api/tabungan/products"}) {
            mvc.perform(post(path).header("Authorization", operator).contentType(MediaType.APPLICATION_JSON).content(opening(CIF, "UJI")))
                    .andExpect(status().isForbidden());
        }
    }
}
