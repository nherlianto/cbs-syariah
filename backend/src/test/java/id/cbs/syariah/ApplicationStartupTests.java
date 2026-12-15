package id.cbs.syariah;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Its own database, so no other test's data can hide or fake what the migrations created. */
@SpringBootTest
class ApplicationStartupTests {

    static final TestDatabase DATABASE = new TestDatabase();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        DATABASE.register(registry);
    }

    /** Tenants, their branches and business dates are created at onboarding (or by the dev seed), not by migrations. */
    @Test
    void migrationsCreateNoTenantData() {
        for (var table : List.of("business_date", "branch", "staff_member", "audit_record")) {
            assertThat(DATABASE.owner().fetchCount(DSL.table(table))).as(table).isZero();
        }
    }
}
