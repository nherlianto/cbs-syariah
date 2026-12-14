package id.cbs.syariah.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.junit.jupiter.api.Test;

class StaffUserTests {

    @Test
    void branchStaffSeeOnlyTheirOwnBranch() {
        var teller = new StaffUser("teller1", "Dev Teller", "ujia", "001", Set.of(StaffRole.TELLER));

        assertThat(teller.canAccessBranch("001")).isTrue();
        assertThat(teller.canAccessBranch("002")).isFalse();
    }

    @Test
    void hqStaffSeeEveryBranch() {
        var hq = new StaffUser("hq1", "Dev HQ", "ujia", "000", Set.of(StaffRole.HQ));

        assertThat(hq.canAccessBranch("002")).isTrue();
    }

    @Test
    void everyStaffUserBelongsToATenant() {
        assertThatThrownBy(() -> new StaffUser("teller1", "Dev Teller", null, "001", Set.of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new StaffUser("teller1", "Dev Teller", " ", "001", Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new StaffUser("teller1", "Dev Teller", "ujia", "001", Set.of()).tenantId()).isEqualTo("ujia");
    }

    @Test
    void aStaffUserCannotHoldThePlatformOperatorRole() {
        assertThatThrownBy(() -> new StaffUser("op1", "Op", "ujia", "001", Set.of(StaffRole.PLATFORM_OPERATOR)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
