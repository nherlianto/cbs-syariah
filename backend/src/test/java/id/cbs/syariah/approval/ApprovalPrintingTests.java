package id.cbs.syariah.approval;

import static org.assertj.core.api.Assertions.assertThat;

import id.cbs.syariah.audit.AuditableAction;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What is asked for may be customer data, and a customer's request has their NIK as its subject. */
class ApprovalPrintingTests {

    @Test
    void nothingThatCarriesTheValuesPrintsThem() {
        var values = Map.<String, Object>of("fullName", "RAHASIA");
        var day = LocalDate.of(2020, 1, 2);
        var stored = new StoredRequest(7, "UJI_CREATE", "UJI", "98765", null, null, "ujia.teller1", values, values, Instant.EPOCH,
                day, day, ApprovalStatus.PENDING, null, null, null, null, null);

        for (var carrier : List.of(stored, stored.forHandler(), new ApprovalPage(List.of(ApprovalView.of(stored)), 0, 20, 1),
                new NewApprovalRequest("UJI_CREATE", "UJI", "98765", null, values, values),
                new AuditableAction("UJI_CREATED", "UJI", "98765", "ujia", "ujia.teller1", "001", day, Instant.EPOCH, values, values, 7L))) {
            assertThat(carrier.toString()).contains("UJI_CREATE").doesNotContain("RAHASIA").doesNotContain("98765");
        }
    }
}
