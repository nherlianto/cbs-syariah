package id.cbs.syariah;

import static id.cbs.syariah.security.TestStaff.callAs;
import static id.cbs.syariah.security.TestStaff.staff;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import id.cbs.syariah.branch.Branches;
import id.cbs.syariah.businessdate.BusinessDates;
import id.cbs.syariah.security.StaffRole;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The dev profile seeds two tenants whose directory records match the users in the Keycloak realm
 * import, so every dev login has a directory entry in its own tenant. Its own database, because
 * the seed must not leak into the other tests.
 */
@SpringBootTest
@ActiveProfiles("dev")
class DevSeedTests {

    static final TestDatabase DATABASE = new TestDatabase();
    static final Path REALM = Path.of("../infra/keycloak/cbs-realm.json");
    static final List<String> TENANTS = List.of("bprsa", "bprsb");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        DATABASE.register(registry);
    }

    @Autowired
    BusinessDates businessDates;

    @Autowired
    Branches branches;

    @Autowired
    org.jooq.DSLContext dsl;

    @Autowired
    org.springframework.transaction.support.TransactionTemplate tx;

    record Login(String tenant, String username, String branch, String email, Set<String> roles) {}

    static String realm() throws IOException {
        return Files.readString(REALM);
    }

    static List<Login> realmLogins() throws IOException {
        List<Map<String, Object>> users = JsonPath.read(realm(), "$.users[*]");
        var logins = new ArrayList<Login>();
        for (var user : users) {
            if (user.containsKey("serviceAccountClientId")) {
                continue; // a client's service account, not a login (cbs-api-admin, issue #12)
            }
            @SuppressWarnings("unchecked")
            var attributes = (Map<String, List<String>>) user.getOrDefault("attributes", Map.of());
            @SuppressWarnings("unchecked")
            var roles = new TreeSet<>((List<String>) user.get("realmRoles"));
            logins.add(new Login(
                    attributes.getOrDefault("tenant", List.of()).stream().findFirst().orElse(null),
                    (String) user.get("username"),
                    attributes.getOrDefault("branch", List.of()).stream().findFirst().orElse(null),
                    (String) user.get("email"),
                    roles));
        }
        return logins;
    }

    @Test
    void eachTenantHasItsHqTellerSupervisorAndDpsLogins() throws IOException {
        var logins = realmLogins();
        for (var tenant : TENANTS) {
            assertThat(logins).filteredOn(l -> tenant.equals(l.tenant()))
                    .extracting(Login::username, Login::roles)
                    .containsExactlyInAnyOrder(
                            org.assertj.core.groups.Tuple.tuple(tenant + ".hq1", Set.of("hq")),
                            org.assertj.core.groups.Tuple.tuple(tenant + ".hq2", Set.of("hq")),
                            org.assertj.core.groups.Tuple.tuple(tenant + ".teller1", Set.of("teller")),
                            org.assertj.core.groups.Tuple.tuple(tenant + ".spv1", Set.of("supervisor")),
                            org.assertj.core.groups.Tuple.tuple(tenant + ".dps1", Set.of("dps")));
        }
    }

    @Test
    void thePlatformOperatorLoginHasNoTenantOrBranch() throws IOException {
        assertThat(realmLogins()).filteredOn(l -> l.tenant() == null)
                .singleElement()
                .satisfies(op -> {
                    assertThat(op.username()).isEqualTo("platform.op1");
                    assertThat(op.roles()).containsExactly("platform_operator");
                    assertThat(op.branch()).isNull();
                });
        List<String> realmRoles = JsonPath.read(realm(), "$.roles.realm[*].name");
        assertThat(realmRoles).contains("platform_operator");
    }

    @Test
    void theRealmPutsTheTenantIntoTheAccessToken() throws IOException {
        List<Map<String, Object>> mappers = JsonPath.read(realm(),
                "$.clients[?(@.clientId == 'cbs-backoffice')].protocolMappers[?(@.name == 'tenant')].config");
        assertThat(mappers).singleElement().satisfies(config -> assertThat(config)
                .containsEntry("user.attribute", "tenant")
                .containsEntry("claim.name", "tenant")
                .containsEntry("access.token.claim", "true"));
    }

    @Test
    void everyTenantLoginHasAMatchingDirectoryRecordInItsTenant() throws IOException {
        var expected = realmLogins().stream()
                .filter(l -> l.tenant() != null)
                .map(l -> List.of(l.tenant(), l.username(), l.branch(), l.email(), "ACTIVE"))
                .toList();

        var directory = DATABASE.owner()
                .fetch("select tenant_id, username, branch_code, email, status from staff_member")
                .map(r -> List.of(r.get(0, String.class), r.get(1, String.class), r.get(2, String.class),
                        r.get(3, String.class), r.get(4, String.class)));

        assertThat(directory).containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void eachTenantHasTheSyntheticChartOfAccountsAndTabunganTemplates() {
        for (var tenant : TENANTS) {
            var accounts = DATABASE.owner().fetch("select code, name from gl_account where tenant_id = ? order by code", tenant)
                    .getValues("name", String.class);
            assertThat(accounts).as("%s chart of accounts", tenant).containsExactly(
                    "Kas", "Kas Teller", "Piutang Murabahah", "Rekening Antar Kantor (RAK)", "Tabungan Wadiah",
                    "Tabungan Mudharabah", "Deposito Mudharabah", "Dana Kebajikan", "Pendapatan Margin Murabahah",
                    "Selisih Pembulatan");
            assertThat(DATABASE.owner().fetchValue("select code from gl_account where tenant_id = ? and purpose = 'RAK'", tenant))
                    .isEqualTo("190.01");
            var templates = DATABASE.owner().fetch("""
                    select transaction_type || ' ' || product || ' ' || role || ' ' || side || ' ' || gl_account_code
                    from journal_template_line where tenant_id = ? and version = 1
                    order by transaction_type, product, side desc""", tenant).getValues(0, String.class);
            assertThat(templates).as("%s templates", tenant).containsExactly(
                    "TABUNGAN_CASH_DEPOSIT TABUNGAN_MUDHARABAH CASH DEBIT 101.02",
                    "TABUNGAN_CASH_DEPOSIT TABUNGAN_MUDHARABAH CUSTOMER_ACCOUNT CREDIT 220.01",
                    "TABUNGAN_CASH_DEPOSIT TABUNGAN_WADIAH CASH DEBIT 101.02",
                    "TABUNGAN_CASH_DEPOSIT TABUNGAN_WADIAH CUSTOMER_ACCOUNT CREDIT 210.01",
                    "TABUNGAN_CASH_WITHDRAWAL TABUNGAN_MUDHARABAH CUSTOMER_ACCOUNT DEBIT 220.01",
                    "TABUNGAN_CASH_WITHDRAWAL TABUNGAN_MUDHARABAH CASH CREDIT 101.02",
                    "TABUNGAN_CASH_WITHDRAWAL TABUNGAN_WADIAH CUSTOMER_ACCOUNT DEBIT 210.01",
                    "TABUNGAN_CASH_WITHDRAWAL TABUNGAN_WADIAH CASH CREDIT 101.02");
        }
    }

    /** Issue #53: each dev tenant can open accounts at once. The DPS approval behind its product says that it is none. */
    @Test
    void eachTenantHasOneSyntheticTabunganProduct() throws IOException {
        for (var tenant : TENANTS) {
            var product = DATABASE.owner().fetchSingle("select p.product_code, p.version, a.opinion_number, a.approval_request_id"
                    + " from tabungan_product_version p join dps_approval a on a.tenant_id = p.tenant_id and a.id = p.dps_approval_id"
                    + " where p.tenant_id = ?", tenant);
            assertThat(product.intoList()).as(tenant).containsExactly("WADIAH", 1, "CONTOH, BUKAN OPINI DPS", 0L);
        }
        assertThat(Files.readString(Path.of("src/main/resources/db/dev/R__dev_seed_tabungan.sql"))).startsWith("-- SYNTHETIC, NOT FOR PRODUCTION.");
    }

    /** The synthetic ledger is dev and test data only: marked as such and outside the production migrations. */
    @Test
    void theSyntheticLedgerIsMarkedNotForProductionAndOnlyInTheDevSeed() throws IOException {
        var seed = Path.of("src/main/resources/db/dev/R__dev_seed_ledger.sql");
        assertThat(Files.readString(seed)).contains("SYNTHETIC, NOT FOR PRODUCTION");
        List<Path> migrations;
        try (var files = Files.list(Path.of("src/main/resources/db/migration"))) {
            migrations = files.toList();
        }
        assertThat(migrations).isNotEmpty();
        for (var migration : migrations) {
            assertThat(Files.readString(migration)).as(migration.toString())
                    .doesNotContain("Kas Teller")
                    .doesNotContain("TABUNGAN_CASH_DEPOSIT");
        }
    }

    @Test
    void eachTenantHasABusinessDateAndTheBranchesItsStaffWorkAt() throws IOException {
        for (var tenant : TENANTS) {
            var hq = staff(tenant, tenant + ".hq1", "001", StaffRole.HQ);
            var seeded = DATABASE.owner().fetchSingle(
                    "select business_date from business_date where tenant_id = ?", tenant).get(0, java.time.LocalDate.class);
            assertThat(seeded).as("%s seeded business date", tenant).isNotNull();
            assertThat(callAs(hq, businessDates::today)).as("%s business date", tenant).isEqualTo(seeded);
            int ownStaff = callAs(hq, () -> tx.execute(s -> dsl.fetchCount(org.jooq.impl.DSL.table("staff_member"))));
            assertThat(ownStaff).as("%s sees only its own five staff", tenant).isEqualTo(5);
            for (var login : realmLogins().stream().filter(l -> tenant.equals(l.tenant())).toList()) {
                assertThat(callAs(hq, () -> branches.exists(login.branch()))).as("%s branch %s", tenant, login.branch()).isTrue();
            }
        }
    }
}
