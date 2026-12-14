package id.cbs.syariah;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.callAsPlatformOperator;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.jooq.DSLContext;
import org.jooq.exception.IntegrityConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * ADR 0008 in the database: the application connects as a role that does not own the tables,
 * every transaction is scoped to the caller's tenant with {@code SET LOCAL app.tenant_id}, and
 * without a tenant no row is visible. Test data is synthetic.
 */
@SpringBootTest
class TenancyTests {

    static final List<String> TENANT_TABLES = List.of("business_date", "branch", "staff_member");
    static final StaffUser STAFF_A = staff("ujia", "ujia.teller1", "001", StaffRole.TELLER);
    static final StaffUser STAFF_B = staff("ujib", "ujib.teller1", "001", StaffRole.TELLER);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.SHARED.register(registry);
    }

    @Autowired
    DSLContext dsl;

    @Autowired
    TransactionTemplate tx;

    final DSLContext owner = TestDatabase.SHARED.owner();

    @BeforeEach
    void seedOneRowPerTableForTenantA() {
        cleanUp();
        owner.execute("insert into business_date (tenant_id, business_date) values ('ujia', date '2020-01-02')");
        owner.execute("insert into branch (tenant_id, code, name) values ('ujia', '001', 'Kantor Pusat')");
        owner.execute("insert into staff_member (tenant_id, username, full_name, email, branch_code, status, created_at, updated_at)"
                + " values ('ujia', 'ujia.teller1', 'Teller', 'teller1@ujia.test', '001', 'ACTIVE', now(), now())");
    }

    @AfterEach
    void cleanUp() {
        for (var table : TENANT_TABLES) {
            owner.execute("delete from " + table + " where tenant_id in ('ujia', 'ujib')");
        }
    }

    int countInTransaction(String table) {
        return tx.execute(s -> dsl.fetchCount(org.jooq.impl.DSL.table(table)));
    }

    // AC4: the application is not the owner

    @Test
    void theApplicationConnectsAsARoleThatDoesNotOwnTheTablesAndCannotBypassRowLevelSecurity() {
        var role = dsl.fetchSingle("select current_user as name, r.rolsuper, r.rolbypassrls"
                + " from pg_roles r where r.rolname = current_user");
        assertThat(role.get("name", String.class)).isEqualTo(TestDatabase.APP_ROLE);
        assertThat(role.get("rolsuper", Boolean.class)).isFalse();
        assertThat(role.get("rolbypassrls", Boolean.class)).isFalse();

        for (var table : TENANT_TABLES) {
            assertThat(dsl.fetchValue("select tableowner from pg_tables where schemaname = 'public' and tablename = ?", table))
                    .as("owner of %s", table)
                    .isEqualTo(TestDatabase.SHARED.ownerRole())
                    .isNotEqualTo(TestDatabase.APP_ROLE);
        }
    }

    @Test
    void flywayMigratesAsTheOwner() {
        var installers = owner.fetch("select distinct installed_by from flyway_schema_history").getValues(0, String.class);
        assertThat(installers).containsExactly(TestDatabase.SHARED.ownerRole());
    }

    @Test
    void theApplicationCannotChangeTheSchemaOrTurnOffRowLevelSecurity() {
        assertThatThrownBy(() -> dsl.execute("alter table branch disable row level security"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> dsl.execute("drop policy tenant_isolation on branch"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> dsl.execute("create table app_owned (id int)"))
                .isInstanceOf(DataAccessException.class);
    }

    // AC5: tenant_id in the keys, row-level security enabled and forced

    @Test
    void everyTenantTableEnablesAndForcesRowLevelSecurity() {
        for (var table : TENANT_TABLES) {
            var flags = owner.fetchSingle("select relrowsecurity, relforcerowsecurity from pg_class"
                    + " where oid = ('public.' || ?)::regclass", table);
            assertThat(flags.get(0, Boolean.class)).as("%s ENABLE ROW LEVEL SECURITY", table).isTrue();
            assertThat(flags.get(1, Boolean.class)).as("%s FORCE ROW LEVEL SECURITY", table).isTrue();
        }
    }

    @Test
    void tenantIdLeadsEveryPrimaryAndUniqueKey() {
        var keys = owner.fetch("""
                select c.relname as table_name, i.relname as index_name, a.attname as first_column
                from pg_index x
                join pg_class c on c.oid = x.indrelid
                join pg_class i on i.oid = x.indexrelid
                join pg_attribute a on a.attrelid = c.oid and a.attnum = x.indkey[0]
                where (x.indisprimary or x.indisunique) and c.relname = any(?)""", (Object) TENANT_TABLES.toArray(String[]::new));

        assertThat(keys.getValues("table_name", String.class)).containsAll(TENANT_TABLES);
        assertThat(keys).allSatisfy(k -> assertThat(k.get("first_column", String.class))
                .as("first column of %s", k.get("index_name"))
                .isEqualTo("tenant_id"));
        assertThat(keys.getValues("index_name", String.class)).contains(
                "business_date_pkey", "branch_pkey", "staff_member_pkey",
                "staff_member_username_key", "staff_member_email_key");
    }

    @Test
    void branchCodesAndUsernamesAreUniquePerTenantNotGlobally() {
        owner.execute("insert into branch (tenant_id, code, name) values ('ujib', '001', 'Kantor Pusat B')");
        owner.execute("insert into staff_member (tenant_id, username, full_name, email, branch_code, status, created_at, updated_at)"
                + " values ('ujib', 'ujia.teller1', 'Teller', 'teller1@ujia.test', '001', 'ACTIVE', now(), now())");

        assertThatThrownBy(() -> owner.execute("insert into branch (tenant_id, code, name) values ('ujia', '001', 'Lagi')"))
                .isInstanceOf(IntegrityConstraintViolationException.class)
                .hasMessageContaining("branch_pkey");
        assertThatThrownBy(() -> owner.execute("insert into staff_member (tenant_id, username, full_name, email, branch_code,"
                        + " status, created_at, updated_at) values ('ujia', 'ujia.teller1', 'X', 'x@ujia.test', '001', 'ACTIVE', now(), now())"))
                .isInstanceOf(IntegrityConstraintViolationException.class)
                .hasMessageContaining("staff_member_username_key");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "UJIA", "u", "uji a"})
    void tenantIdsMustBeWellFormed(String tenantId) {
        assertThatThrownBy(() -> owner.execute("insert into branch (tenant_id, code, name) values (?, '009', 'X')", tenantId))
                .isInstanceOf(IntegrityConstraintViolationException.class)
                .hasMessageContaining("branch_tenant_id_check");
    }

    // AC3: SET LOCAL app.tenant_id from the token's tenant

    @Test
    void everyTransactionIsScopedToTheCallersTenant() {
        String setting = callAs(STAFF_A, () -> tx.execute(s -> String.valueOf(dsl.fetchValue("select current_setting('app.tenant_id')"))));
        assertThat(setting).isEqualTo("ujia");

        assertThat(callAs(STAFF_A, () -> TENANT_TABLES.stream().map(this::countInTransaction).toList()))
                .containsExactly(1, 1, 1);
        assertThat(callAs(STAFF_B, () -> TENANT_TABLES.stream().map(this::countInTransaction).toList()))
                .containsExactly(0, 0, 0);
    }

    @Test
    void theTenantIsSetLocallySoItEndsWithTheTransaction() {
        callAs(STAFF_A, () -> tx.execute(s -> dsl.fetchCount(org.jooq.impl.DSL.table("branch"))));

        // Outside a transaction nothing resets the setting, and Hikari hands this thread back the
        // connection it just used, so a session-level SET would still be visible here.
        Map<String, Object> after = dsl.fetchSingle(
                "select coalesce(current_setting('app.tenant_id', true), '') as tenant, (select count(*) from branch) as branches").intoMap();
        assertThat(after).containsEntry("tenant", "").containsEntry("branches", 0L);
    }

    @Test
    void aTransactionWithoutATenantSeesNoRows() {
        assertThat(TENANT_TABLES.stream().map(this::countInTransaction).toList()).containsExactly(0, 0, 0);
    }

    @Test
    void statementsOutsideATransactionSeeNoRows() {
        for (var table : TENANT_TABLES) {
            assertThat(dsl.fetchCount(org.jooq.impl.DSL.table(table))).as(table).isZero();
        }
    }

    @Test
    void aPlatformOperatorSeesNoTenantRows() {
        assertThat(callAsPlatformOperator("platform.op1", () -> TENANT_TABLES.stream().map(this::countInTransaction).toList()))
                .containsExactly(0, 0, 0);
    }

    @Test
    void withoutATenantNothingCanBeWritten() {
        assertThatThrownBy(() -> tx.execute(s -> dsl.execute("insert into branch (code, name) values ('002', 'Cabang')")))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");
        assertThatThrownBy(() -> tx.execute(s -> dsl.execute(
                        "insert into branch (tenant_id, code, name) values ('ujia', '002', 'Cabang')")))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");
        int updated = tx.execute(s -> dsl.execute("update branch set name = 'Diubah'"));
        int deleted = tx.execute(s -> dsl.execute("delete from staff_member"));
        assertThat(updated).isZero();
        assertThat(deleted).isZero();

        assertThat(owner.fetchValue("select name from branch where tenant_id = 'ujia' and code = '001'")).isEqualTo("Kantor Pusat");
        assertThat(owner.fetchCount(org.jooq.impl.DSL.table("staff_member"), org.jooq.impl.DSL.field("tenant_id").eq("ujia"))).isOne();
    }

    @Test
    void rowsWrittenUnderATenantGetThatTenantWithoutTheCodeNamingIt() {
        callAs(STAFF_B, () -> tx.execute(s -> dsl.execute("insert into branch (code, name) values ('002', 'Cabang B')")));

        assertThat(owner.fetchValue("select tenant_id from branch where code = '002'")).isEqualTo("ujib");
    }

    @Test
    void theBusinessDateTableHoldsOneRowPerTenant() {
        assertThatThrownBy(() -> owner.execute(
                        "insert into business_date (tenant_id, business_date) values ('ujia', ?)", LocalDate.of(2020, 1, 3)))
                .isInstanceOf(IntegrityConstraintViolationException.class)
                .hasMessageContaining("business_date_pkey");
        owner.execute("insert into business_date (tenant_id, business_date) values ('ujib', ?)", LocalDate.of(2020, 1, 3));
    }
}
