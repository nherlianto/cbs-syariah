package id.cbs.syariah.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import java.util.UUID;
import javax.sql.DataSource;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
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

    final DSLContext owner = TestDatabase.SHARED.owner();
    final String role = "role_check_" + UUID.randomUUID().toString().replace("-", "");
    final String password = UUID.randomUUID().toString();

    @AfterEach
    void dropRole() {
        owner.execute("drop table if exists " + role + "_owned");
        owner.execute("drop role if exists " + role);
        owner.execute("drop role if exists " + role + "_group");
    }

    @Test
    void refusesARoleThatOwnsATableThroughMembership() {
        owner.execute("create role " + role + "_group nologin");
        owner.execute("create role " + role + " login password '" + password + "'");
        owner.execute("create table " + role + "_owned (id int)");
        owner.execute("alter table " + role + "_owned owner to " + role + "_group");
        owner.execute("grant " + role + "_group to " + role);

        assertThatThrownBy(() -> checkAs(role).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(role);
    }

    @Test
    void refusesAMemberOfABypassingRole() {
        owner.execute("create role " + role + "_group nologin bypassrls");
        owner.execute("create role " + role + " login password '" + password + "'");
        owner.execute("grant " + role + "_group to " + role);

        assertThatThrownBy(() -> checkAs(role).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(role);
    }

    DatabaseRoleCheck checkAs(String username) {
        return new DatabaseRoleCheck(TestDatabase.SHARED.dataSource(username, password));
    }

    @Test
    void acceptsTheApplicationRole() {
        assertThatCode(() -> new DatabaseRoleCheck(applicationDataSource).afterPropertiesSet()).doesNotThrowAnyException();
    }

    @Test
    void acceptsAPlainLoginRole() {
        owner.execute("create role " + role + " login password '" + password + "'");

        assertThatCode(() -> checkAs(role).afterPropertiesSet()).doesNotThrowAnyException();
    }

    @Test
    void refusesASuperuser() {
        var check = new DatabaseRoleCheck(TestDatabase.SHARED.ownerDataSource());

        assertThatThrownBy(check::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(TestDatabase.SHARED.ownerRole());
    }

    @Test
    void refusesARoleThatBypassesRowLevelSecurity() {
        owner.execute("create role " + role + " login bypassrls password '" + password + "'");

        assertThatThrownBy(() -> checkAs(role).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(role);
    }

    @Test
    void refusesARoleThatOwnsATable() {
        owner.execute("create role " + role + " login password '" + password + "'");
        owner.execute("create table " + role + "_owned (id int)");
        owner.execute("alter table " + role + "_owned owner to " + role);

        assertThatThrownBy(() -> checkAs(role).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(role);
    }
}
