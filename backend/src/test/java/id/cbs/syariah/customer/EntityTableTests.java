package id.cbs.syariah.customer;

import static id.cbs.syariah.customer.CustomerTableTests.customer;
import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** What the database itself refuses about entities, whatever the code does (issue #42, R4, R6, R10, R15, R19, R27). */
@SpringBootTest
class EntityTableTests {

    static final StaffUser STAFF_A = staff("ujia", "ujia.hq1", "001", StaffRole.HQ);
    static final StaffUser STAFF_B = staff("ujib", "ujib.hq1", "001", StaffRole.HQ);
    static final String[] TABLES = {"customer_entity_licence", "customer_entity_owner", "customer_entity_person", "customer_entity"};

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
    @AfterEach
    void cleanUp() {
        for (var table : TABLES) {
            owner.execute("delete from " + table + " where tenant_id in ('ujia', 'ujib')");
        }
        owner.execute("delete from customer where tenant_id in ('ujia', 'ujib')");
    }

    int as(StaffUser staff, String sql) {
        return callAs(staff, () -> tx.execute(s -> dsl.execute(sql)));
    }

    static String cif(String tenant, String cifNumber) {
        return "insert into customer (tenant_id, cif_number, customer_type, home_branch_code, full_name, address_street, address_kelurahan,"
                + " address_kecamatan, address_city, address_province, address_postal_code, mobile_number, source_of_funds, purpose,"
                + " created_at, updated_at) values ('" + tenant + "', '" + cifNumber + "', 'ENTITY', '001', 'Usaha Uji', 'Jalan Uji 1', 'Uji',"
                + " 'Uji', 'Uji', 'Uji', '00000', '0210000000', 'REVENUE', 'SAVING', now(), now())";
    }

    static String entity(String tenant, String cifNumber, String npwp) {
        return "insert into customer_entity (tenant_id, cif_number, legal_form, npwp, established_in, established_on, deed_number, deed_date,"
                + " registration_number, line_of_business, activities, owners_stated_on) values ('" + tenant + "', '" + cifNumber
                + "', 'PT', '" + npwp + "', 'Uji', date '2010-01-01', '1', date '2010-01-01', 'AHU', 'Uji', 'Uji', date '2019-01-01')";
    }

    static String licence(String tenant) {
        return "insert into customer_entity_licence (tenant_id, cif_number, sequence, type, number, issued_on) values ('" + tenant
                + "', '0000000001', 1, 'NIB', '1', date '2010-01-01')";
    }

    static String owner(String tenant, int sequence, String nik) {
        return "insert into customer_entity_owner (tenant_id, cif_number, sequence, type, name, identity_number, percentage) values ('"
                + tenant + "', '0000000001', " + sequence + ", 'PERSON', 'Uji', '" + nik + "', 50)";
    }

    /** A member of management who represents the entity by position and is a beneficial owner. */
    static String person(String tenant, int sequence, String nik) {
        return "insert into customer_entity_person (tenant_id, cif_number, sequence, nik, full_name, birth_date, pep_status, position,"
                + " authority_basis, mobile_number, ownership_basis, risk_level, birth_place, gender, marital_status, address_street,"
                + " address_kelurahan, address_kecamatan, address_city, address_province, address_postal_code, occupation, source_of_funds,"
                + " yearly_income) values ('" + tenant + "', '0000000001', " + sequence + ", '" + nik + "', 'Orang Uji', date '1985-03-02',"
                + " 'NONE', 'Direktur', 'POSITION', '080000000000', 'OWNERSHIP', 'LOW', 'Uji', 'MALE', 'SINGLE', 'Uji', 'Uji', 'Uji', 'Uji',"
                + " 'Uji', '00000', 'Uji', 'SALARY', 0)";
    }

    void oneEntity() {
        as(STAFF_A, cif("ujia", "0000000001"));
        as(STAFF_A, entity("ujia", "0000000001", "0000000000000001"));
        as(STAFF_A, licence("ujia"));
        as(STAFF_A, owner("ujia", 1, "0001010101800001"));
        as(STAFF_A, person("ujia", 1, "0001010101800001"));
    }

    // Individuals are as strict as before

    @ParameterizedTest
    @ValueSource(strings = {"nik", "birth_date", "birth_place", "gender", "marital_status", "nationality", "mother_maiden_name",
            "occupation", "yearly_income", "acts_for_self", "pep_status"})
    void anIndividualStillNeedsEveryColumn(String column) {
        as(STAFF_A, customer("ujia", "0000000002", "0001010101800002"));

        assertThatThrownBy(() -> as(STAFF_A, "update customer set " + column + " = null"))
                .rootCause().hasMessageContaining("customer_individual_check");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "nik = '0001010101800001'", "alias = 'A'", "birth_date = date '1980-01-01'", "birth_place = 'A'", "gender = 'MALE'",
        "marital_status = 'SINGLE'", "nationality = 'ID'", "mother_maiden_name = 'A'", "occupation = 'A'", "employer_name = 'A'",
        "yearly_income = 1", "net_worth = 1", "acts_for_self = true", "pep_status = 'NONE'"})
    void anEntityHasNothingOfAnIndividual(String change) {
        oneEntity();

        assertThatThrownBy(() -> as(STAFF_A, "update customer set " + change)).rootCause().hasMessageContaining("customer_entity_check");
    }

    @Test
    void eachTypeHasItsOwnSourcesOfFunds() {
        oneEntity();
        as(STAFF_A, customer("ujia", "0000000002", "0001010101800002"));

        assertThatThrownBy(() -> as(STAFF_A, "update customer set source_of_funds = 'SALARY' where cif_number = '0000000001'"))
                .rootCause().hasMessageContaining("customer_source_of_funds_check");
        assertThatThrownBy(() -> as(STAFF_A, "update customer set source_of_funds = 'REVENUE' where cif_number = '0000000002'"))
                .rootCause().hasMessageContaining("customer_source_of_funds_check");
    }

    @Test
    void anIndividualCannotHaveEntityData() {
        as(STAFF_A, customer("ujia", "0000000001", "0001010101800001"));

        assertThatThrownBy(() -> as(STAFF_A, entity("ujia", "0000000001", "0000000000000001")))
                .rootCause().hasMessageContaining("customer_entity_customer_fkey");
    }

    // Entities

    @Test
    void anNpwpIsUniqueWithinATenantOnly() {
        oneEntity();
        as(STAFF_A, cif("ujia", "0000000002"));

        assertThatThrownBy(() -> as(STAFF_A, entity("ujia", "0000000002", "0000000000000001")))
                .rootCause().hasMessageContaining("customer_entity_npwp_key");
        as(STAFF_B, cif("ujib", "0000000001"));
        assertThatCode(() -> as(STAFF_B, entity("ujib", "0000000001", "0000000000000001"))).doesNotThrowAnyException();
    }

    @Test
    void nobodyIsListedTwice() {
        oneEntity();

        assertThatThrownBy(() -> as(STAFF_A, person("ujia", 2, "0001010101800001")))
                .rootCause().hasMessageContaining("customer_entity_person_nik_key");
        assertThatThrownBy(() -> as(STAFF_A, owner("ujia", 2, "0001010101800001")))
                .rootCause().hasMessageContaining("customer_entity_owner_once_key");
    }

    @Test
    void aTenantNeitherReadsNorWritesAnothersEntities() {
        oneEntity();
        // So that only row-level security stands between tenant B and these keys.
        as(STAFF_B, cif("ujib", "0000000001"));

        for (var table : TABLES) {
            int visible = callAs(STAFF_B, () -> tx.execute(s -> dsl.fetchCount(org.jooq.impl.DSL.table(table))));
            assertThat(visible).isZero();
        }
        for (var insert : new String[] {entity("ujia", "0000000009", "0000000000000009"), licence("ujia"),
                owner("ujia", 2, "0001010101800002"), person("ujia", 2, "0001010101800002")}) {
            assertThatThrownBy(() -> as(STAFF_B, insert)).rootCause().hasMessageContaining("row-level security");
        }
        assertThat(as(STAFF_B, "update customer_entity set npwp = '0000000000000009'")).isZero();
        for (var list : new String[] {"customer_entity_licence", "customer_entity_owner", "customer_entity_person"}) {
            assertThat(as(STAFF_B, "delete from " + list)).isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"delete from customer_entity", "truncate customer_entity cascade",
            "update customer_entity set cif_number = '0000000009'", "update customer_entity set tenant_id = 'ujib'",
            "update customer_entity set customer_type = 'ENTITY'", "update customer_entity_licence set number = '2'",
            "update customer_entity_owner set percentage = 1", "update customer_entity_person set full_name = 'Lain'",
            "truncate customer_entity_licence", "truncate customer_entity_owner", "truncate customer_entity_person"})
    void theApplicationCannotDeleteAnEntityOrRewriteAList(String sql) {
        oneEntity();

        assertThatThrownBy(() -> as(STAFF_A, sql)).rootCause().hasMessageContaining("permission denied");
    }

    @ParameterizedTest
    @ValueSource(strings = {"npwp = '123'", "legal_form = 'UD'", "amendment_number = '1'", "amendment_date = date '2012-01-01'",
            "registration_number = null", "deed_number = ' '"})
    void malformedEntityDataIsRefused(String change) {
        oneEntity();

        assertThatThrownBy(() -> as(STAFF_A, "update customer_entity set " + change)).rootCause().hasMessageContaining("check constraint");
    }

    /** As the owner, because the application cannot update a list. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "customer_entity_licence | type = 'OTHER'", "customer_entity_licence | type_other = 'Izin'",
        "customer_entity_owner | percentage = 0", "customer_entity_owner | percentage = 100.01", "customer_entity_owner | identity_number = '1'",
        "customer_entity_person | nik = '1'",
        "customer_entity_person | position = null",
        "customer_entity_person | mobile_number = null",
        "customer_entity_person | authority_basis = null",
        "customer_entity_person | authority_basis = 'POWER_OF_ATTORNEY'",
        "customer_entity_person | power_number = '1'",
        "customer_entity_person | ownership_basis = null",
        "customer_entity_person | ownership_basis = 'CONTROL'",
        "customer_entity_person | occupation = null", "customer_entity_person | yearly_income = null",
        "customer_entity_person | risk_level = null", "customer_entity_person | address_city = null",
        "customer_entity_person | pep_status = 'PEP'",
        "customer_entity_person | current_street = 'Jalan Lain'", "customer_entity_person | employer_phone = '0210000000'",
        "customer_entity_person | source_of_funds = 'OTHER'", "customer_entity_person | source_of_funds_other = 'Hibah'"})
    void malformedListsAreRefused(String table, String change) {
        oneEntity();

        assertThatThrownBy(() -> owner.execute("update " + table + " set " + change + " where tenant_id = 'ujia'"))
                .hasMessageContaining("check constraint");
    }

    @Test
    void aPersonHasARole() {
        oneEntity();

        assertThatThrownBy(() -> as(STAFF_A, "insert into customer_entity_person (cif_number, sequence, nik, full_name, birth_date, pep_status)"
                + " values ('0000000001', 2, '0001010101800002', 'Uji', date '1985-03-02', 'NONE')"))
                .rootCause().hasMessageContaining("customer_entity_person_role_check");
    }
}
