package id.cbs.syariah.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class StaffUserTests {

    @Test
    void branchStaffSeeOnlyTheirOwnBranch() {
        var teller = new StaffUser("teller1", "Dev Teller", "001", Set.of(StaffRole.TELLER));

        assertThat(teller.canAccessBranch("001")).isTrue();
        assertThat(teller.canAccessBranch("002")).isFalse();
    }

    @Test
    void hqStaffSeeEveryBranch() {
        var hq = new StaffUser("hq1", "Dev HQ", "000", Set.of(StaffRole.HQ));

        assertThat(hq.canAccessBranch("002")).isTrue();
    }
}
