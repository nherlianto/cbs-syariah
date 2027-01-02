package id.cbs.syariah.deposit;

import id.cbs.syariah.TestDatabase;
import id.cbs.syariah.ledger.LedgerTestData;
import java.time.LocalDate;
import org.jooq.DSLContext;

/**
 * Tenants with the synthetic ledger (synthetic, not for production), invented customers and a synthetic product,
 * written as the table owner.
 */
final class TabunganTestData {

    private static final DSLContext OWNER = TestDatabase.SHARED.owner();

    private TabunganTestData() {}

    static void reset(String... tenants) {
        for (var tenant : tenants) {
            for (var table : new String[] {"tabungan_movement", "tabungan_account", "tabungan_product_version", "dps_approval",
                    "tabungan_counter", "approval_request", "customer_entity", "customer_risk_level", "customer"}) {
                OWNER.execute("delete from " + table + " where tenant_id = ?", tenant);
            }
        }
        LedgerTestData.reset(tenants);
    }

    /** An individual whose name is "Nasabah Uji" and the number. */
    static void customer(String tenant, String cifNumber, String branch, String riskLevel) {
        OWNER.execute("insert into customer (tenant_id, cif_number, home_branch_code, nik, full_name, birth_date, birth_place, gender,"
                + " marital_status, nationality, mother_maiden_name, address_street, address_kelurahan, address_kecamatan, address_city,"
                + " address_province, address_postal_code, mobile_number, occupation, source_of_funds, yearly_income, purpose,"
                + " acts_for_self, pep_status, created_at, updated_at) values (?, ?, ?, '000101' || ?, 'Nasabah Uji ' || ?,"
                + " date '1980-01-01', 'Kota Uji', 'MALE', 'SINGLE', 'ID', 'Ibu Uji', 'Jalan Uji 1', 'Uji', 'Uji', 'Uji',"
                + " 'Uji', '00000', '080000000000', 'Uji', 'SALARY', 0, 'SAVING', true, 'NONE', now(), now())",
                tenant, cifNumber, branch, cifNumber, Integer.parseInt(cifNumber));
        riskLevel(tenant, cifNumber, 1, riskLevel);
    }

    static void entity(String tenant, String cifNumber, String branch) {
        OWNER.execute("insert into customer (tenant_id, cif_number, customer_type, home_branch_code, full_name, address_street,"
                + " address_kelurahan, address_kecamatan, address_city, address_province, address_postal_code, mobile_number,"
                + " source_of_funds, purpose, created_at, updated_at) values (?, ?, 'ENTITY', ?, 'Usaha Uji',"
                + " 'Jalan Uji 1', 'Uji', 'Uji', 'Uji', 'Uji', '00000', '0210000000', 'REVENUE', 'SAVING', now(), now())",
                tenant, cifNumber, branch);
        OWNER.execute("insert into customer_entity (tenant_id, cif_number, legal_form, npwp, established_in, established_on, deed_number,"
                + " deed_date, registration_number, line_of_business, activities, owners_stated_on) values (?, ?, 'PT',"
                + " '0000000000000001', 'Uji', date '2010-01-01', '1', date '2010-01-01', 'AHU', 'Uji', 'Uji', date '2019-01-01')",
                tenant, cifNumber);
        riskLevel(tenant, cifNumber, 1, "LOW");
    }

    static void riskLevel(String tenant, String cifNumber, int sequence, String level) {
        OWNER.execute("insert into customer_risk_level (tenant_id, cif_number, sequence, level, reason, pep_status, business_date, maker,"
                + " checker, approval_request_id, recorded_at) values (?, ?, ?, ?, 'Uji', 'NONE', date '2020-01-02', 'pembuat',"
                + " 'pemeriksa', 1, now())", tenant, cifNumber, sequence, level);
    }

    /** A version of a product with its DPS approval, without asking for either. */
    static void product(String tenant, String code, int version, String minimumFirstDeposit, String minimumBalance) {
        long approval = OWNER.fetchSingle("insert into dps_approval (tenant_id, subject_type, subject_id, fatwa, opinion_number, opinion_date,"
                + " approved_by, business_date, approval_request_id, recorded_at) values (?, 'TABUNGAN_PRODUCT', ?, 'Fatwa Uji', 'Opini Uji',"
                + " date '2020-01-01', 'dps', date '2020-01-02', 1, now()) returning id", tenant, code + " v" + version).get(0, Long.class);
        OWNER.execute("insert into tabungan_product_version (tenant_id, product_code, version, name, akad, minimum_first_deposit,"
                + " minimum_balance, dps_approval_id) values (?, ?, ?, 'Tabungan Uji', 'WADIAH', cast(? as numeric), cast(? as numeric), ?)",
                tenant, code, version, minimumFirstDeposit, minimumBalance, approval);
    }

    static void tenant(String tenant, LocalDate businessDate) {
        LedgerTestData.tenant(tenant, businessDate);
    }
}
