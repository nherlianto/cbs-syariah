package id.cbs.syariah.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import java.util.UUID;
import javax.sql.DataSource;
import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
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
        member(role);

        assertThatThrownBy(() -> checkAs(role).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(role);
    }

    @Test
    void refusesAMemberOfABypassingRole() {
        owner.execute("create role " + role + "_group nologin bypassrls");
        owner.execute("create role " + role + " login password '" + password + "'");
        owner.execute("grant " + role + "_group to " + role);
        member(role);

        assertThatThrownBy(() -> checkAs(role).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(role);
    }

    /** Makes the login a member of the application role, so a test fails only for the property it is about. */
    void member(String login) {
        owner.execute("grant " + TestDatabase.APP_ROLE + " to " + login);
    }

    DatabaseRoleCheck checkAs(String username) {
        return new DatabaseRoleCheck(TestDatabase.SHARED.dataSource(username, password));
    }

    @Test
    void acceptsTheApplicationRole() {
        assertThatCode(() -> new DatabaseRoleCheck(applicationDataSource).afterPropertiesSet()).doesNotThrowAnyException();
    }

    @Test
    void acceptsALoginThatIsAMemberOfTheApplicationRoleAndCanUseItsGrants() {
        owner.execute("create role " + role + " login password '" + password + "'");
        owner.execute("grant " + TestDatabase.APP_ROLE + " to " + role);

        assertThatCode(() -> checkAs(role).afterPropertiesSet()).doesNotThrowAnyException();
        // The grants V4 gives the application role reach the login through membership.
        assertThatCode(() -> DSL.using(TestDatabase.SHARED.dataSource(role, password), SQLDialect.POSTGRES)
                        .fetchCount(DSL.table("staff_member")))
                .doesNotThrowAnyException();
    }

    @Test
    void refusesALoginThatIsNotAMemberOfTheApplicationRole() {
        // Such a login has none of the table grants, so every query would fail with "permission denied".
        owner.execute("create role " + role + " login password '" + password + "'");

        assertThatThrownBy(() -> checkAs(role).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(role)
                .hasMessageContaining(TestDatabase.APP_ROLE);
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
        member(role);

        assertThatThrownBy(() -> checkAs(role).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(role);
    }

    @Test
    void refusesARoleThatOwnsATable() {
        owner.execute("create role " + role + " login password '" + password + "'");
        owner.execute("create table " + role + "_owned (id int)");
        owner.execute("alter table " + role + "_owned owner to " + role);
        member(role);

        assertThatThrownBy(() -> checkAs(role).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(role);
    }
}
