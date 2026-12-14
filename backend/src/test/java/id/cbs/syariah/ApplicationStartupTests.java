package id.cbs.syariah;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class ApplicationStartupTests {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    /** Tenants, their branches and business dates are created at onboarding (or by the dev seed), not by migrations. */
    @Test
    void migrationsCreateNoTenantData() {
        var owner = TestDatabase.SHARED.owner();
        for (var table : List.of("business_date", "branch", "staff_member")) {
            assertThat(owner.fetchCount(DSL.table(table), DSL.field("tenant_id").notIn("ujia", "ujib")))
                    .as(table)
                    .isZero();
        }
    }
}
