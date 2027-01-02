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

    static final List<String> TENANT_TABLES = List.of("business_date", "branch", "staff_member", "audit_record",
            "gl_account", "journal_template", "journal_template_line", "journal_counter", "journal", "journal_line",
            "approval_request", "approval_setting",
            "customer", "customer_risk_level", "customer_counter",
            "customer_entity", "customer_entity_licence", "customer_entity_owner", "customer_entity_person",
            "eod_run", "gl_balance_snapshot", "control_account",
            "dps_approval", "tabungan_product_version", "tabungan_account", "tabungan_movement", "tabungan_counter");
    /** Spring Batch's own tables, the one exception to ADR 0008 (issue #21, C4): they hold no tenant's data. */
    static final List<String> BATCH_TABLES = List.of("batch_job_instance", "batch_job_execution",
            "batch_job_execution_params", "batch_job_execution_context", "batch_step_execution", "batch_step_execution_context");
    /** How many rows of each table the setup seeds for tenant A, in the order of {@link #TENANT_TABLES}. */
    static final List<Integer> SEEDED_ROWS = List.of(1, 1, 1, 1, 2, 1, 2, 1, 1, 2, 1, 1, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1,
            1, 1, 1, 1, 1);
    static final List<Integer> NO_ROWS = TENANT_TABLES.stream().map(t -> 0).toList();
    /** Append-only tables, which even their owner can only clear whole. */
    static final List<String> APPEND_ONLY_TABLES = List.of("audit_record", "journal_line", "journal", "gl_balance_snapshot");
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
        owner.execute("insert into audit_record (tenant_id, username, branch_code, business_date, occurred_at, action, subject_type)"
                + " values ('ujia', 'ujia.teller1', '001', date '2020-01-02', now(), 'UJI_DICATAT', 'UJI')");
        owner.execute("insert into gl_account (tenant_id, code, name) values ('ujia', '101.02', 'Kas Teller'),"
                + " ('ujia', '210.01', 'Tabungan Wadiah')");
        owner.execute("insert into journal_template (tenant_id, transaction_type, product, version, effective_from)"
                + " values ('ujia', 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, date '2020-01-01')");
        owner.execute("insert into journal_template_line (tenant_id, transaction_type, product, version, role, side, gl_account_code)"
                + " values ('ujia', 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, 'CASH', 'DEBIT', '101.02'),"
                + " ('ujia', 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, 'CUSTOMER_ACCOUNT', 'CREDIT', '210.01')");
        owner.execute("insert into journal_counter (tenant_id, last_number) values ('ujia', 1)");
        owner.execute("insert into approval_request (tenant_id, kind, subject_type, subject_id, maker, maker_branch_code, after,"
                + " made_at, business_date, last_decision_date, status) values ('ujia', 'UJI_UBAH', 'UJI', '1', 'ujia.teller1', '001',"
                + " '{}', now(), date '2020-01-02', date '2020-01-09', 'PENDING')");
        owner.execute("insert into approval_setting (tenant_id, expiry_business_days) values ('ujia', 5)");
        owner.execute("insert into customer (tenant_id, cif_number, home_branch_code, nik, full_name, birth_date, birth_place, gender,"
                + " marital_status, nationality, mother_maiden_name, address_street, address_kelurahan, address_kecamatan, address_city,"
                + " address_province, address_postal_code, mobile_number, occupation, source_of_funds, yearly_income, purpose,"
                + " acts_for_self, pep_status, created_at, updated_at) values ('ujia', '0000000001', '001', '0001010101800001',"
                + " 'Nasabah Uji', date '1980-01-01', 'Kota Uji', 'MALE', 'SINGLE', 'ID', 'Ibu Uji', 'Jalan Uji 1', 'Uji', 'Uji', 'Uji',"
                + " 'Uji', '00000', '080000000000', 'Uji', 'SALARY', 0, 'SAVING', true, 'NONE', now(), now())");
        owner.execute("insert into customer_risk_level (tenant_id, cif_number, sequence, level, reason, pep_status, business_date, maker,"
                + " checker, approval_request_id, recorded_at) values ('ujia', '0000000001', 1, 'LOW', 'Uji', 'NONE', date '2020-01-02',"
                + " 'ujia.teller1', 'ujia.spv1', 1, now())");
        owner.execute("insert into customer_counter (tenant_id, last_number) values ('ujia', 1)");
        owner.execute("insert into customer (tenant_id, cif_number, customer_type, home_branch_code, full_name, address_street,"
                + " address_kelurahan, address_kecamatan, address_city, address_province, address_postal_code, mobile_number,"
                + " source_of_funds, purpose, created_at, updated_at) values ('ujia', '0000000002', 'ENTITY', '001', 'Usaha Uji',"
                + " 'Jalan Uji 1', 'Uji', 'Uji', 'Uji', 'Uji', '00000', '0210000000', 'REVENUE', 'SAVING', now(), now())");
        owner.execute("insert into customer_entity (tenant_id, cif_number, legal_form, npwp, established_in, established_on, deed_number,"
                + " deed_date, registration_number, line_of_business, activities, owners_stated_on) values ('ujia', '0000000002', 'PT',"
                + " '0000000000000001', 'Uji', date '2010-01-01', '1', date '2010-01-01', 'AHU', 'Uji', 'Uji', date '2019-01-01')");
        owner.execute("insert into customer_entity_licence (tenant_id, cif_number, sequence, type, number, issued_on)"
                + " values ('ujia', '0000000002', 1, 'NIB', '1', date '2010-01-01')");
        owner.execute("insert into customer_entity_owner (tenant_id, cif_number, sequence, type, name, identity_number, percentage)"
                + " values ('ujia', '0000000002', 1, 'PERSON', 'Orang Uji', '0001010101800001', 100)");
        owner.execute("insert into customer_entity_person (tenant_id, cif_number, sequence, nik, full_name, birth_date, pep_status,"
                + " position) values ('ujia', '0000000002', 1, '0001010101800001', 'Orang Uji', date '1980-01-01', 'NONE', 'Direktur')");
        owner.execute("insert into eod_run (tenant_id, business_date, next_business_date, status, started_at, approval_request_id)"
                + " values ('ujia', date '2020-01-02', date '2020-01-03', 'RUNNING', now(), 1)");
        owner.execute("insert into gl_balance_snapshot (tenant_id, business_date, gl_account_code, branch_code, balance)"
                + " values ('ujia', date '2020-01-02', '101.02', '001', 100)");
        owner.execute("insert into control_account (tenant_id, product, gl_account_code) values ('ujia', 'TABUNGAN_WADIAH', '210.01')");
        // A journal and its lines commit together, or the database rejects the journal.
        owner.transaction(t -> {
            t.dsl().execute("insert into journal (tenant_id, number, business_date, posted_at, transaction_type, product,"
                    + " template_version, idempotency_key, reference, posted_by, line_count) values ('ujia', 1, date '2020-01-02',"
                    + " now(), 'TABUNGAN_CASH_DEPOSIT', 'TABUNGAN_WADIAH', 1, 'k1', 'r1', 'ujia.teller1', 2)");
            t.dsl().execute("insert into journal_line (tenant_id, journal_number, line_number, role, gl_account_code, branch_code,"
                    + " side, amount) values ('ujia', 1, 1, 'CASH', '101.02', '001', 'DEBIT', 100),"
                    + " ('ujia', 1, 2, 'CUSTOMER_ACCOUNT', '210.01', '001', 'CREDIT', 100)");
        });
        owner.execute("insert into dps_approval (tenant_id, subject_type, subject_id, fatwa, opinion_number, opinion_date, approved_by,"
                + " business_date, approval_request_id, recorded_at) values ('ujia', 'TABUNGAN_PRODUCT', 'UJI v1', 'Fatwa Uji', 'Opini Uji',"
                + " date '2020-01-01', 'ujia.dps1', date '2020-01-02', 1, now())");
        owner.execute("insert into tabungan_product_version (tenant_id, product_code, version, name, akad, minimum_first_deposit,"
                + " minimum_balance, dps_approval_id) select 'ujia', 'UJI', 1, 'Tabungan Uji', 'WADIAH', 0, 0, id from dps_approval"
                + " where tenant_id = 'ujia'");
        // An account's balance and its last movement commit together, or the database rejects them.
        owner.transaction(t -> {
            t.dsl().execute("insert into tabungan_account (tenant_id, account_number, cif_number, product_code, product_version, branch_code,"
                    + " opened_on, balance, akad_confirmed, maker, checker, approval_request_id, created_at) values ('ujia', '000000000018',"
                    + " '0000000001', 'UJI', 1, '001', date '2020-01-02', 100, true, 'ujia.teller1', 'ujia.spv1', 1, now())");
            t.dsl().execute("insert into tabungan_movement (tenant_id, account_number, sequence, type, amount, balance_after,"
                    + " cash_branch_code, business_date, occurred_at, made_by, journal_number, idempotency_key) values ('ujia',"
                    + " '000000000018', 1, 'CASH_DEPOSIT', 100, 100, '001', date '2020-01-02', now(), 'ujia.teller1', 1, 'k1')");
        });
        owner.execute("insert into tabungan_counter (tenant_id, last_number) values ('ujia', 1)");
    }

    @AfterEach
    void cleanUp() {
        owner.execute("truncate " + String.join(", ", APPEND_ONLY_TABLES));
        // Children before parents: template lines before templates, accounts last.
        for (var table : TENANT_TABLES.reversed()) {
            if (!APPEND_ONLY_TABLES.contains(table)) {
                owner.execute("delete from " + table + " where tenant_id in ('ujia', 'ujib')");
            }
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
                "staff_member_username_key", "staff_member_email_key", "audit_record_pkey",
                "gl_account_pkey", "gl_account_purpose_key", "journal_template_pkey", "journal_template_effective_key",
                "journal_template_line_pkey", "journal_counter_pkey", "journal_pkey", "journal_idempotency_key", "journal_reverses_key",
                "journal_line_pkey", "approval_request_pkey", "approval_request_pending_key", "approval_setting_pkey",
                "dps_approval_pkey", "tabungan_product_version_pkey", "tabungan_product_version_dps_approval_key", "tabungan_account_pkey",
                "tabungan_movement_pkey", "tabungan_movement_journal_key", "tabungan_movement_idempotency_key", "tabungan_movement_reverses_key",
                "tabungan_counter_pkey");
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
    @ValueSource(strings = {"", "UJIA", "u", "uji a", "1uji", "uji-a", "uji'a"})
    void tenantIdsMustBeWellFormed(String tenantId) {
        assertThatThrownBy(() -> owner.execute("insert into branch (tenant_id, code, name) values (?, '009', 'X')", tenantId))
                .isInstanceOf(IntegrityConstraintViolationException.class)
                .hasMessageContaining("branch_tenant_id_check");
    }

    @Test
    void tenantIdsAreTwoToThirtyTwoCharacters() {
        for (var shortest : List.of("ua", "a".repeat(32))) {
            owner.execute("insert into branch (tenant_id, code, name) values (?, '009', 'X')", shortest);
            owner.execute("delete from branch where tenant_id = ?", shortest);
        }

        assertThatThrownBy(() -> owner.execute("insert into branch (tenant_id, code, name) values (?, '009', 'X')", "a".repeat(33)))
                .isInstanceOf(org.jooq.exception.DataAccessException.class)
                .hasMessageContaining("character varying(32)");
    }

    // AC3: SET LOCAL app.tenant_id from the token's tenant

    @Test
    void everyTransactionIsScopedToTheCallersTenant() {
        String setting = callAs(STAFF_A, () -> tx.execute(s -> String.valueOf(dsl.fetchValue("select current_setting('app.tenant_id')"))));
        assertThat(setting).isEqualTo("ujia");

        assertThat(callAs(STAFF_A, () -> TENANT_TABLES.stream().map(this::countInTransaction).toList()))
                .containsExactlyElementsOf(SEEDED_ROWS);
        assertThat(callAs(STAFF_B, () -> TENANT_TABLES.stream().map(this::countInTransaction).toList()))
                .containsExactlyElementsOf(NO_ROWS);
    }

    @Test
    void theTenantIsSetLocallySoItEndsWithTheTransaction() {
        Object pidInTransaction = callAs(STAFF_A, () -> tx.execute(s -> dsl.fetchValue("select pg_backend_pid()")));

        // Outside a transaction nothing resets the setting, so on the same connection a session-level
        // SET would still be visible here.
        Map<String, Object> after = dsl.fetchSingle("select pg_backend_pid() as pid,"
                + " coalesce(current_setting('app.tenant_id', true), '') as tenant, (select count(*) from branch) as branches").intoMap();
        assertThat(after.get("pid")).as("same pooled connection").isEqualTo(pidInTransaction);
        assertThat(after).containsEntry("tenant", "").containsEntry("branches", 0L);
    }

    @Test
    void aTransactionWithoutATenantSeesNoRows() {
        assertThat(TENANT_TABLES.stream().map(this::countInTransaction).toList()).containsExactlyElementsOf(NO_ROWS);
    }

    /** A repository method that forgot @Transactional sees nothing, even for a logged-in staff member. */
    @Test
    void statementsOutsideATransactionSeeNoRowsEvenForAuthenticatedStaff() {
        List<Integer> counts = callAs(STAFF_A, () -> TENANT_TABLES.stream()
                .map(table -> dsl.fetchCount(org.jooq.impl.DSL.table(table)))
                .toList());
        assertThat(counts).containsExactlyElementsOf(NO_ROWS);
    }

    /** ADR 0008: every table the application can touch is tenant-scoped, so a new one cannot slip through. */
    @Test
    void everyTableTheApplicationCanAccessIsTenantScoped() {
        var accessible = owner.fetch("""
                select c.relname as table_name, c.relrowsecurity, c.relforcerowsecurity,
                       exists (select from pg_attribute a where a.attrelid = c.oid and a.attname = 'tenant_id'
                               and not a.attisdropped) as has_tenant_id,
                       (select array_agg(p.polname || ':' || pg_get_expr(p.polqual, p.polrelid) || ':'
                                         || pg_get_expr(p.polwithcheck, p.polrelid))
                        from pg_policy p where p.polrelid = c.oid) as policies
                from pg_class c join pg_namespace n on n.oid = c.relnamespace
                where n.nspname not in ('pg_catalog', 'information_schema', 'batch') and n.nspname not like 'pg\\_toast%'
                  and c.relkind in ('r', 'p', 'v', 'm', 'f')
                  and (has_table_privilege(?, c.oid, 'SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER')
                       or has_any_column_privilege(?, c.oid, 'SELECT, INSERT, UPDATE, REFERENCES'))""",
                TestDatabase.APP_ROLE, TestDatabase.APP_ROLE);

        assertThat(accessible.getValues("table_name", String.class)).containsExactlyInAnyOrderElementsOf(TENANT_TABLES);
        assertThat(accessible).allSatisfy(t -> {
            var table = t.get("table_name");
            assertThat(t.get("has_tenant_id", Boolean.class)).as("%s has tenant_id", table).isTrue();
            assertThat(t.get("relrowsecurity", Boolean.class)).as("%s RLS", table).isTrue();
            assertThat(t.get("relforcerowsecurity", Boolean.class)).as("%s forced RLS", table).isTrue();
            // Policies are permissive, so any extra one would widen access: exactly the tenant check, both ways.
            assertThat(t.get("policies", String[].class)).as("%s policies", table).containsExactly(
                    "tenant_isolation:((tenant_id)::text = (current_tenant_id())::text):((tenant_id)::text = (current_tenant_id())::text)");
        });
    }

    @Test
    void theBatchSchemaHoldsOnlySpringBatchsOwnTables() {
        assertThat(owner.fetch("select tablename from pg_tables where schemaname = 'batch'").getValues(0, String.class))
                .containsExactlyInAnyOrderElementsOf(BATCH_TABLES);
    }

    @Test
    void aPlatformOperatorSeesNoTenantRows() {
        assertThat(callAsPlatformOperator("platform.op1", () -> TENANT_TABLES.stream().map(this::countInTransaction).toList()))
                .containsExactlyElementsOf(NO_ROWS);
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
