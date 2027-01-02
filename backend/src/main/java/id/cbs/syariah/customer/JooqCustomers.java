package id.cbs.syariah.customer;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.lower;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.trueCondition;
import static org.jooq.impl.DSL.val;

import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.springframework.stereotype.Repository;

/**
 * The current tenant's customers (row-level security): individuals, and what they share with the entities of
 * {@link JooqEntities}, which are the number sequence, the risk levels and the search.
 */
@Repository
class JooqCustomers {

    /** Who asked for and approved a change, for the history of risk levels. */
    record Approved(long approvalRequestId, String maker, String checker, LocalDate businessDate, Instant at) {}

    static final Table<Record> CUSTOMER = table(name("customer"));
    static final Field<String> CIF_NUMBER = column("cif_number", String.class);
    static final Field<String> CUSTOMER_TYPE = column("customer_type", String.class);
    static final Field<String> HOME_BRANCH_CODE = column("home_branch_code", String.class);
    private static final Field<String> NIK = column("nik", String.class);
    static final Field<String> FULL_NAME = column("full_name", String.class);
    private static final Field<LocalDate> BIRTH_DATE = column("birth_date", LocalDate.class);
    private static final Field<String> MOTHER_MAIDEN_NAME = column("mother_maiden_name", String.class);

    static final Table<Record> RISK_LEVEL = table("customer_risk_level");
    private static final Field<Integer> SEQUENCE = field("customer_risk_level.sequence", Integer.class);
    static final Field<String> LEVEL = field("customer_risk_level.level", String.class);
    static final Field<String> RISK_REASON = field("customer_risk_level.reason", String.class);
    private static final Field<String> RISK_CIF_NUMBER = field("customer_risk_level.cif_number", String.class);

    /** The level in force is the last one. */
    static final Condition IN_FORCE = RISK_CIF_NUMBER.eq(CIF_NUMBER)
            .and(SEQUENCE.eq(select(field("max(l.sequence)", Integer.class)).from("customer_risk_level l")
                    .where(field("l.cif_number", String.class).eq(CIF_NUMBER))));

    /** Every column of a {@link Customer} in {@code customer}. */
    private static final List<Field<?>> COLUMNS = Stream.<Field<?>>concat(
            Stream.of("cif_number", "home_branch_code", "nik", "full_name", "alias", "birth_place", "gender", "marital_status",
                    "nationality", "mother_maiden_name", "address_street", "address_kelurahan", "address_kecamatan", "address_city",
                    "address_province", "address_postal_code", "current_street", "current_kelurahan", "current_kecamatan",
                    "current_city", "current_province", "current_postal_code", "mobile_number", "email", "occupation",
                    "employer_name", "employer_address", "employer_phone", "source_of_funds", "source_of_funds_other", "purpose",
                    "purpose_other", "pep_status").map(name -> column(name, String.class)),
            Stream.of(column("birth_date", LocalDate.class), column("yearly_income", BigDecimal.class),
                    column("net_worth", BigDecimal.class), column("acts_for_self", Boolean.class))).toList();

    private static final Table<Record> ENTITY = table(name("customer_entity"));
    private static final Field<String> ENTITY_CIF_NUMBER = field(name("customer_entity", "cif_number"), String.class);
    private static final Field<String> LEGAL_FORM = field(name("customer_entity", "legal_form"), String.class);
    private static final Field<String> NPWP = field(name("customer_entity", "npwp"), String.class);

    private static final Table<Record> COUNTER = table("customer_counter");
    private static final Field<Long> LAST_NUMBER = field("last_number", Long.class);

    private final DSLContext dsl;

    JooqCustomers(DSLContext dsl) {
        this.dsl = dsl;
    }

    /**
     * Locks the tenant's counter until the transaction ends. Every applied change takes it first, so each
     * one sees the customers the one before it left.
     */
    void lockRegister() {
        // tenant_id defaults to the transaction's tenant.
        dsl.insertInto(COUNTER).set(LAST_NUMBER, 0L).onConflict(field("tenant_id")).doNothing().execute();
        dsl.select(LAST_NUMBER).from(COUNTER).forUpdate().fetchSingle();
    }

    /** The next CIF number. The caller holds {@link #lockRegister}. */
    String nextNumber() {
        long number = dsl.update(COUNTER).set(LAST_NUMBER, LAST_NUMBER.plus(1)).where(trueCondition())
                .returningResult(LAST_NUMBER).fetchSingle().value1();
        return "%010d".formatted(number);
    }

    /** The individual with this number. */
    Optional<Customer> find(String cifNumber) {
        return find(CIF_NUMBER.eq(cifNumber));
    }

    /** The individual, unless it belongs to a branch closed to the staff member. */
    Optional<Customer> findVisibleTo(StaffUser staff, String cifNumber) {
        return find(CIF_NUMBER.eq(cifNumber).and(inBranchOpenTo(staff)));
    }

    private Optional<Customer> find(Condition condition) {
        return dsl.select(COLUMNS).select(LEVEL, RISK_REASON)
                .from(CUSTOMER).join(RISK_LEVEL).on(IN_FORCE)
                .where(condition).and(CUSTOMER_TYPE.eq(CustomerType.INDIVIDUAL.name()))
                .fetchOptional(JooqCustomers::toCustomer);
    }

    /** The customer with this NIK, other than {@code exceptCifNumber}, which may be {@code null}. */
    List<CustomerMatch> findByNik(String nik, String exceptCifNumber) {
        return matches(NIK.eq(nik), exceptCifNumber);
    }

    /** Customers with the same date of birth, and the same name or mother's maiden name in any case. */
    List<CustomerMatch> findPossibleDuplicates(CustomerData data, String exceptCifNumber) {
        return matches(BIRTH_DATE.eq(data.birthDate()).and(
                lower(FULL_NAME).eq(lower(val(data.fullName()))).or(lower(MOTHER_MAIDEN_NAME).eq(lower(val(data.motherMaidenName()))))),
                exceptCifNumber);
    }

    List<CustomerMatch> matches(Condition condition, String exceptCifNumber) {
        return dsl.select(CIF_NUMBER, HOME_BRANCH_CODE).from(CUSTOMER)
                .where(condition).and(exceptCifNumber == null ? noCondition() : CIF_NUMBER.ne(exceptCifNumber))
                .orderBy(CIF_NUMBER)
                .fetch(r -> new CustomerMatch(r.value1(), r.value2()));
    }

    CustomerPage search(CustomerSearch search, StaffUser staff, int page, int size) {
        var condition = inBranchOpenTo(staff);
        if (search.cifNumber() != null) {
            condition = condition.and(CIF_NUMBER.eq(search.cifNumber()));
        }
        if (search.nik() != null) {
            condition = condition.and(NIK.eq(search.nik()));
        }
        if (search.npwp() != null) {
            condition = condition.and(CIF_NUMBER.in(select(ENTITY_CIF_NUMBER).from(ENTITY).where(NPWP.eq(search.npwp()))));
        }
        if (search.name() != null) {
            condition = condition.and(lower(FULL_NAME).like(lower(val(escapeLike(search.name()) + "%")), '\\'));
        }
        if (search.birthDate() != null) {
            condition = condition.and(BIRTH_DATE.eq(search.birthDate()));
        }
        long total = dsl.fetchCount(CUSTOMER, condition);
        var content = dsl.select(CIF_NUMBER, CUSTOMER_TYPE, FULL_NAME, BIRTH_DATE, NIK, LEGAL_FORM, NPWP, HOME_BRANCH_CODE, LEVEL)
                .from(CUSTOMER).join(RISK_LEVEL).on(IN_FORCE)
                .leftJoin(ENTITY).on(ENTITY_CIF_NUMBER.eq(CIF_NUMBER))
                .where(condition)
                .orderBy(lower(FULL_NAME), CIF_NUMBER)
                .limit(size)
                .offset((long) page * size)
                .fetch(r -> new CustomerPage.Row(r.value1(), CustomerType.valueOf(r.value2()), r.value3(), r.value4(),
                        CustomerPage.mask(r.value5()), r.value6() == null ? null : LegalForm.valueOf(r.value6()),
                        CustomerPage.mask(r.value7()), r.value8(), RiskLevel.valueOf(r.value9())));
        return new CustomerPage(content, page, size, total);
    }

    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** The branch rule of {@link StaffUser#canAccessBranch}. */
    static Condition inBranchOpenTo(StaffUser staff) {
        return staff.hasRole(StaffRole.HQ) ? noCondition() : HOME_BRANCH_CODE.eq(staff.branchCode());
    }

    void insert(Customer customer, Approved approved) {
        var columns = columns(customer.customer());
        columns.put(field("cif_number"), customer.cifNumber());
        columns.put(field("home_branch_code"), customer.homeBranchCode());
        columns.put(field("created_at"), utc(approved.at()));
        columns.put(field("updated_at"), utc(approved.at()));
        dsl.insertInto(CUSTOMER).set(columns).execute();
        addRiskLevel(customer.cifNumber(), customer.customer(), approved);
    }

    /** Changes everything but the number and home branch. */
    void update(String cifNumber, CustomerData data, Approved approved) {
        var columns = columns(data);
        columns.put(field("updated_at"), utc(approved.at()));
        dsl.update(CUSTOMER).set(columns).where(CIF_NUMBER.eq(cifNumber)).execute();
    }

    void addRiskLevel(String cifNumber, CustomerData data, Approved approved) {
        addRiskLevel(cifNumber, data.riskLevel(), data.riskReason(), data.pepStatus(), approved);
    }

    /** @param pepStatus the one the level was given for */
    void addRiskLevel(String cifNumber, RiskLevel level, String reason, PepStatus pepStatus, Approved approved) {
        int last = dsl.select(field("coalesce(max(sequence), 0)", Integer.class)).from(RISK_LEVEL)
                .where(RISK_CIF_NUMBER.eq(cifNumber)).fetchSingle().value1();
        dsl.insertInto(RISK_LEVEL)
                .set(field("cif_number"), cifNumber)
                .set(field("sequence"), last + 1)
                .set(field("level"), level.name())
                .set(field("reason"), reason)
                .set(field("pep_status"), pepStatus.name())
                .set(field("business_date"), approved.businessDate())
                .set(field("maker"), approved.maker())
                .set(field("checker"), approved.checker())
                .set(field("approval_request_id"), approved.approvalRequestId())
                .set(field("recorded_at"), utc(approved.at()))
                .execute();
    }

    private static Map<Field<?>, Object> columns(CustomerData data) {
        var columns = new LinkedHashMap<Field<?>, Object>();
        text(columns, "nik", data.nik());
        text(columns, "full_name", data.fullName());
        text(columns, "alias", data.alias());
        columns.put(field("birth_date", LocalDate.class), data.birthDate());
        text(columns, "birth_place", data.birthPlace());
        text(columns, "gender", data.gender().name());
        text(columns, "marital_status", data.maritalStatus().name());
        text(columns, "nationality", data.nationality());
        text(columns, "mother_maiden_name", data.motherMaidenName());
        address(columns, "address", data.address());
        address(columns, "current", data.currentAddress());
        text(columns, "mobile_number", data.mobileNumber());
        text(columns, "email", data.email());
        text(columns, "occupation", data.occupation());
        employer(columns, data.employer());
        text(columns, "source_of_funds", data.sourceOfFunds().name());
        text(columns, "source_of_funds_other", data.sourceOfFundsOther());
        columns.put(field("yearly_income", BigDecimal.class), data.yearlyIncome());
        columns.put(field("net_worth", BigDecimal.class), data.netWorth());
        text(columns, "purpose", data.purpose().name());
        text(columns, "purpose_other", data.purposeOther());
        columns.put(field("acts_for_self", Boolean.class), data.actsForSelf());
        text(columns, "pep_status", data.pepStatus().name());
        return columns;
    }

    static void employer(Map<Field<?>, Object> columns, Employer employer) {
        text(columns, "employer_name", employer == null ? null : employer.name());
        text(columns, "employer_address", employer == null ? null : employer.address());
        text(columns, "employer_phone", employer == null ? null : employer.phone());
    }

    static void address(Map<Field<?>, Object> columns, String prefix, Address address) {
        text(columns, prefix + "_street", address == null ? null : address.street());
        text(columns, prefix + "_kelurahan", address == null ? null : address.kelurahan());
        text(columns, prefix + "_kecamatan", address == null ? null : address.kecamatan());
        text(columns, prefix + "_city", address == null ? null : address.city());
        text(columns, prefix + "_province", address == null ? null : address.province());
        text(columns, prefix + "_postal_code", address == null ? null : address.postalCode());
    }

    static void text(Map<Field<?>, Object> columns, String name, String value) {
        columns.put(field(name, String.class), value);
    }

    private static Customer toCustomer(Record r) {
        var data = new CustomerData(text(r, "nik"), text(r, "full_name"), text(r, "alias"), r.get("birth_date", LocalDate.class),
                text(r, "birth_place"), Gender.valueOf(text(r, "gender")), MaritalStatus.valueOf(text(r, "marital_status")),
                text(r, "nationality"), text(r, "mother_maiden_name"), toAddress(r, "address"), toAddress(r, "current"),
                text(r, "mobile_number"), text(r, "email"), text(r, "occupation"),
                toEmployer(r),
                SourceOfFunds.valueOf(text(r, "source_of_funds")), text(r, "source_of_funds_other"),
                r.get("yearly_income", BigDecimal.class), r.get("net_worth", BigDecimal.class), Purpose.valueOf(text(r, "purpose")),
                text(r, "purpose_other"), r.get("acts_for_self", Boolean.class), PepStatus.valueOf(text(r, "pep_status")),
                RiskLevel.valueOf(r.get(LEVEL)), r.get(RISK_REASON));
        return new Customer(text(r, "cif_number"), text(r, "home_branch_code"), data);
    }

    static Employer toEmployer(Record r) {
        return text(r, "employer_name") == null ? null
                : new Employer(text(r, "employer_name"), text(r, "employer_address"), text(r, "employer_phone"));
    }

    static Address toAddress(Record r, String prefix) {
        return text(r, prefix + "_street") == null ? null
                : new Address(text(r, prefix + "_street"), text(r, prefix + "_kelurahan"), text(r, prefix + "_kecamatan"),
                        text(r, prefix + "_city"), text(r, prefix + "_province"), text(r, prefix + "_postal_code"));
    }

    private static <T> Field<T> column(String name, Class<T> type) {
        return field(name("customer", name), type);
    }

    static String text(Record r, String name) {
        return r.get(name, String.class);
    }

    static OffsetDateTime utc(Instant at) {
        return OffsetDateTime.ofInstant(at, ZoneOffset.UTC);
    }
}
