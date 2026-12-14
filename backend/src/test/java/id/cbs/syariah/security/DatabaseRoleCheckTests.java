package id.cbs.syariah.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Row-level security only holds if the application is not connected as an owner or a role that bypasses it. */
@SpringBootTest
class DatabaseRoleCheckTests {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    DataSource applicationDataSource;

    @Test
    void acceptsTheApplicationRole() {
        assertThatCode(() -> new DatabaseRoleCheck(applicationDataSource).afterPropertiesSet()).doesNotThrowAnyException();
    }

    @Test
    void refusesToStartAsTheTableOwnerOrASuperuser() {
        var check = new DatabaseRoleCheck(TestDatabase.SHARED.ownerDataSource());

        assertThatThrownBy(check::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(TestDatabase.SHARED.ownerRole());
    }
}
