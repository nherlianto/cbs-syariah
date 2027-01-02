package id.cbs.syariah.customer;

import static id.cbs.syariah.customer.JooqCustomers.CIF_NUMBER;
import static id.cbs.syariah.customer.JooqCustomers.CUSTOMER;
import static id.cbs.syariah.customer.JooqCustomers.CUSTOMER_TYPE;
import static id.cbs.syariah.customer.JooqCustomers.FULL_NAME;
import static id.cbs.syariah.customer.JooqCustomers.address;
import static id.cbs.syariah.customer.JooqCustomers.employer;
import static id.cbs.syariah.customer.JooqCustomers.text;
import static id.cbs.syariah.customer.JooqCustomers.toAddress;
import static id.cbs.syariah.customer.JooqCustomers.toEmployer;
import static id.cbs.syariah.customer.JooqCustomers.utc;
import static org.jooq.impl.DSL.asterisk;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.val;

import id.cbs.syariah.customer.JooqCustomers.Approved;
import id.cbs.syariah.security.StaffUser;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.springframework.stereotype.Repository;

/** The entities among the current tenant's customers, with their licences, owners and people. */
@Repository
class JooqEntities {

    private static final Table<Record> ENTITY = table(name("customer_entity"));
    private static final Table<Record> LICENCE = table(name("customer_entity_licence"));
    private static final Table<Record> OWNER = table(name("customer_entity_owner"));
    private static final Table<Record> PERSON = table(name("customer_entity_person"));
    private static final Field<String> ENTITY_CIF_NUMBER = field(name("customer_entity", "cif_number"), String.class);
    private static final Field<String> NPWP = field(name("customer_entity", "npwp"), String.class);
    /** In {@link #LICENCE}, {@link #OWNER} and {@link #PERSON}. */
    private static final Field<String> LIST_CIF_NUMBER = field(name("cif_number"), String.class);
    private static final Field<Integer> LIST_SEQUENCE = field(name("sequence"), Integer.class);

    /** What an {@link Entity} keeps in {@code customer}. */
    private static final List<Field<?>> SHARED_COLUMNS = Stream.of("cif_number", "home_branch_code", "full_name",
                    "address_street", "address_kelurahan", "address_kecamatan", "address_city", "address_province",
                    "address_postal_code", "current_street", "current_kelurahan", "current_kecamatan", "current_city",
                    "current_province", "current_postal_code", "mobile_number", "email", "source_of_funds", "source_of_funds_other",
                    "purpose", "purpose_other")
            .<Field<?>>map(column -> field(name("customer", column), String.class)).toList();

    /** Every column of {@link #ENTITY} but its key. */
    private static final List<Field<?>> OWN_COLUMNS = Stream.<Field<?>>concat(
            Stream.of("legal_form", "npwp", "established_in", "deed_number", "amendment_number", "registration_number",
                    "line_of_business", "activities").map(column -> field(name("customer_entity", column), String.class)),
            Stream.of("established_on", "deed_date", "amendment_date", "owners_stated_on")
                    .map(column -> field(name("customer_entity", column), LocalDate.class))).toList();

    private final DSLContext dsl;
    private final JooqCustomers customers;

    JooqEntities(DSLContext dsl, JooqCustomers customers) {
        this.dsl = dsl;
        this.customers = customers;
    }

    Optional<Entity> find(String cifNumber) {
        return find(CIF_NUMBER.eq(cifNumber));
    }

    /** The entity, unless it belongs to a branch closed to the staff member. */
    Optional<Entity> findVisibleTo(StaffUser staff, String cifNumber) {
        return find(CIF_NUMBER.eq(cifNumber).and(JooqCustomers.inBranchOpenTo(staff)));
    }

    private Optional<Entity> find(Condition condition) {
        return dsl.select(SHARED_COLUMNS).select(OWN_COLUMNS).select(JooqCustomers.LEVEL, JooqCustomers.RISK_REASON)
                .from(CUSTOMER).join(ENTITY).on(ENTITY_CIF_NUMBER.eq(CIF_NUMBER))
                .join(JooqCustomers.RISK_LEVEL).on(JooqCustomers.IN_FORCE)
                .where(condition)
                .fetchOptional(this::toEntity);
    }

    /** The entity with this NPWP, other than {@code exceptCifNumber}, which may be {@code null}. */
    List<CustomerMatch> findByNpwp(String npwp, String exceptCifNumber) {
        return customers.matches(CIF_NUMBER.in(select(ENTITY_CIF_NUMBER).from(ENTITY).where(NPWP.eq(npwp))), exceptCifNumber);
    }

    /** Entities with the same name or a licence number of this one, ignoring capitals, spaces and punctuation. */
    List<CustomerMatch> findPossibleDuplicates(EntityData data, String exceptCifNumber) {
        var numbers = data.licenceNumbers().stream().map(number -> essence(val(number))).toList();
        return customers.matches(CUSTOMER_TYPE.eq(CustomerType.ENTITY.name()).and(
                essence(FULL_NAME).eq(essence(val(data.name())))
                        .or(CIF_NUMBER.in(select(LIST_CIF_NUMBER).from(LICENCE)
                                .where(essence(field(name("number"), String.class)).in(numbers))))),
                exceptCifNumber);
    }

    /** Spelled as in the indexes of V12. */
    private static Field<String> essence(Field<String> text) {
        return field("regexp_replace(lower({0}), '[^[:alnum:]]', '', 'g')", String.class, text);
    }

    /** The caller adds the risk level. */
    void insert(Entity entity, Approved approved) {
        var shared = sharedColumns(entity.entity());
        shared.put(field("cif_number"), entity.cifNumber());
        shared.put(field("customer_type"), CustomerType.ENTITY.name());
        shared.put(field("home_branch_code"), entity.homeBranchCode());
        shared.put(field("created_at"), utc(approved.at()));
        shared.put(field("updated_at"), utc(approved.at()));
        dsl.insertInto(CUSTOMER).set(shared).execute();
        var own = ownColumns(entity.entity());
        own.put(field("cif_number"), entity.cifNumber());
        dsl.insertInto(ENTITY).set(own).execute();
        insertLists(entity.cifNumber(), entity.entity());
    }

    /** Changes everything but the number and home branch, and replaces the lists. */
    void update(String cifNumber, EntityData data, Approved approved) {
        var shared = sharedColumns(data);
        shared.put(field("updated_at"), utc(approved.at()));
        dsl.update(CUSTOMER).set(shared).where(CIF_NUMBER.eq(cifNumber)).execute();
        dsl.update(ENTITY).set(ownColumns(data)).where(ENTITY_CIF_NUMBER.eq(cifNumber)).execute();
        for (var list : List.of(LICENCE, OWNER, PERSON)) {
            dsl.deleteFrom(list).where(LIST_CIF_NUMBER.eq(cifNumber)).execute();
        }
        insertLists(cifNumber, data);
    }

    private void insertLists(String cifNumber, EntityData data) {
        insertList(LICENCE, cifNumber, data.licences(), JooqEntities::columns);
        insertList(OWNER, cifNumber, data.owners(), JooqEntities::columns);
        insertList(PERSON, cifNumber, data.people(), JooqEntities::columns);
    }

    private <T> void insertList(Table<Record> list, String cifNumber, List<T> items, Function<T, Map<Field<?>, Object>> columnsOf) {
        for (int i = 0; i < items.size(); i++) {
            var columns = columnsOf.apply(items.get(i));
            columns.put(LIST_CIF_NUMBER, cifNumber);
            columns.put(LIST_SEQUENCE, i + 1);
            dsl.insertInto(list).set(columns).execute();
        }
    }

    private static Map<Field<?>, Object> sharedColumns(EntityData data) {
        var columns = new LinkedHashMap<Field<?>, Object>();
        text(columns, "full_name", data.name());
        address(columns, "address", data.address());
        address(columns, "current", data.businessAddress());
        text(columns, "mobile_number", data.phone());
        text(columns, "email", data.email());
        text(columns, "source_of_funds", data.sourceOfFunds().name());
        text(columns, "source_of_funds_other", data.sourceOfFundsOther());
        text(columns, "purpose", data.purpose().name());
        text(columns, "purpose_other", data.purposeOther());
        return columns;
    }

    private static Map<Field<?>, Object> ownColumns(EntityData data) {
        var columns = new LinkedHashMap<Field<?>, Object>();
        text(columns, "legal_form", data.legalForm().name());
        text(columns, "npwp", data.npwp());
        text(columns, "established_in", data.establishedIn());
        date(columns, "established_on", data.establishedOn());
        text(columns, "deed_number", data.deedNumber());
        date(columns, "deed_date", data.deedDate());
        text(columns, "amendment_number", data.amendmentNumber());
        date(columns, "amendment_date", data.amendmentDate());
        text(columns, "registration_number", data.registrationNumber());
        text(columns, "line_of_business", data.lineOfBusiness());
        text(columns, "activities", data.activities());
        date(columns, "owners_stated_on", data.ownersStatedOn());
        return columns;
    }

    private static Map<Field<?>, Object> columns(Licence licence) {
        var columns = new LinkedHashMap<Field<?>, Object>();
        text(columns, "type", licence.type().name());
        text(columns, "type_other", licence.typeOther());
        text(columns, "number", licence.number());
        date(columns, "issued_on", licence.issuedOn());
        return columns;
    }

    private static Map<Field<?>, Object> columns(Owner owner) {
        var columns = new LinkedHashMap<Field<?>, Object>();
        text(columns, "type", owner.type().name());
        text(columns, "name", owner.name());
        text(columns, "identity_number", owner.identityNumber());
        columns.put(field(name("percentage"), BigDecimal.class), owner.percentage());
        return columns;
    }

    /** Only the columns of the roles the person has; the others stay empty. */
    private static Map<Field<?>, Object> columns(Person person) {
        var columns = new LinkedHashMap<Field<?>, Object>();
        text(columns, "nik", person.nik());
        text(columns, "full_name", person.fullName());
        date(columns, "birth_date", person.birthDate());
        text(columns, "pep_status", person.pepStatus().name());
        if (person.management() != null) {
            columns.put(field(name("position"), String.class), person.management().position());
        }
        var representative = person.representative();
        if (representative != null) {
            text(columns, "authority_basis", representative.basis().name());
            text(columns, "power_number", representative.powerNumber());
            date(columns, "power_date", representative.powerDate());
            text(columns, "mobile_number", representative.mobileNumber());
        }
        var owner = person.beneficialOwner();
        if (owner != null) {
            text(columns, "ownership_basis", owner.basis().name());
            text(columns, "ownership_description", owner.description());
            text(columns, "risk_level", owner.riskLevel().name());
            text(columns, "alias", owner.alias());
            text(columns, "birth_place", owner.birthPlace());
            text(columns, "gender", owner.gender().name());
            text(columns, "marital_status", owner.maritalStatus().name());
            address(columns, "address", owner.address());
            address(columns, "current", owner.currentAddress());
            text(columns, "occupation", owner.occupation());
            employer(columns, owner.employer());
            text(columns, "source_of_funds", owner.sourceOfFunds().name());
            text(columns, "source_of_funds_other", owner.sourceOfFundsOther());
            columns.put(field("yearly_income", BigDecimal.class), owner.yearlyIncome());
        }
        return columns;
    }

    private static void date(Map<Field<?>, Object> columns, String name, LocalDate value) {
        columns.put(field(name, LocalDate.class), value);
    }

    private Entity toEntity(Record r) {
        var cifNumber = text(r, "cif_number");
        var data = new EntityData(text(r, "full_name"), LegalForm.valueOf(text(r, "legal_form")), text(r, "npwp"),
                text(r, "established_in"), date(r, "established_on"), text(r, "deed_number"), date(r, "deed_date"),
                text(r, "amendment_number"), date(r, "amendment_date"), text(r, "registration_number"),
                list(LICENCE, cifNumber, JooqEntities::toLicence), text(r, "line_of_business"), text(r, "activities"),
                toAddress(r, "address"), toAddress(r, "current"), text(r, "mobile_number"), text(r, "email"),
                EntitySourceOfFunds.valueOf(text(r, "source_of_funds")), text(r, "source_of_funds_other"),
                Purpose.valueOf(text(r, "purpose")), text(r, "purpose_other"), list(OWNER, cifNumber, JooqEntities::toOwner),
                date(r, "owners_stated_on"), list(PERSON, cifNumber, JooqEntities::toPerson),
                RiskLevel.valueOf(r.get(JooqCustomers.LEVEL)), r.get(JooqCustomers.RISK_REASON));
        return new Entity(cifNumber, text(r, "home_branch_code"), data);
    }

    private <T> List<T> list(Table<Record> list, String cifNumber, Function<Record, T> toItem) {
        return dsl.select(asterisk()).from(list).where(LIST_CIF_NUMBER.eq(cifNumber)).orderBy(LIST_SEQUENCE).fetch(toItem::apply);
    }

    private static Licence toLicence(Record r) {
        return new Licence(LicenceType.valueOf(text(r, "type")), text(r, "type_other"), text(r, "number"), date(r, "issued_on"));
    }

    private static Owner toOwner(Record r) {
        return new Owner(OwnerType.valueOf(text(r, "type")), text(r, "name"), text(r, "identity_number"),
                r.get("percentage", BigDecimal.class));
    }

    private static Person toPerson(Record r) {
        var management = text(r, "position") == null ? null : new Management(text(r, "position"));
        var representative = text(r, "authority_basis") == null ? null
                : new Representative(AuthorityBasis.valueOf(text(r, "authority_basis")), text(r, "power_number"), date(r, "power_date"),
                        text(r, "mobile_number"));
        return new Person(text(r, "full_name"), text(r, "nik"), date(r, "birth_date"), PepStatus.valueOf(text(r, "pep_status")),
                management, representative, toBeneficialOwner(r));
    }

    private static BeneficialOwner toBeneficialOwner(Record r) {
        if (text(r, "ownership_basis") == null) {
            return null;
        }
        return new BeneficialOwner(OwnershipBasis.valueOf(text(r, "ownership_basis")), text(r, "ownership_description"),
                RiskLevel.valueOf(text(r, "risk_level")), text(r, "alias"), text(r, "birth_place"), Gender.valueOf(text(r, "gender")),
                MaritalStatus.valueOf(text(r, "marital_status")), toAddress(r, "address"), toAddress(r, "current"), text(r, "occupation"),
                toEmployer(r), SourceOfFunds.valueOf(text(r, "source_of_funds")), text(r, "source_of_funds_other"),
                r.get("yearly_income", BigDecimal.class));
    }

    private static LocalDate date(Record r, String name) {
        return r.get(name, LocalDate.class);
    }
}
