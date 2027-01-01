package id.cbs.syariah.staff;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.lower;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.val;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.springframework.stereotype.Repository;

@Repository
class JooqStaffMemberRepository implements StaffMemberRepository {

    private static final Table<Record> STAFF_MEMBER = table("staff_member");
    private static final Field<Long> ID = field("id", Long.class);
    private static final Field<String> USERNAME = field("username", String.class);
    private static final Field<String> FULL_NAME = field("full_name", String.class);
    private static final Field<String> EMAIL = field("email", String.class);
    private static final Field<String> BRANCH_CODE = field("branch_code", String.class);
    private static final Field<String> STATUS = field("status", String.class);
    private static final Field<OffsetDateTime> CREATED_AT = field("created_at", OffsetDateTime.class);
    private static final Field<OffsetDateTime> UPDATED_AT = field("updated_at", OffsetDateTime.class);

    private final DSLContext dsl;

    JooqStaffMemberRepository(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public long insert(NewStaffMember member, StaffStatus status, Instant at) {
        var timestamp = utc(at);
        return dsl.insertInto(STAFF_MEMBER)
                .set(USERNAME, member.username())
                .set(FULL_NAME, member.fullName())
                .set(EMAIL, member.email())
                .set(BRANCH_CODE, member.branchCode())
                .set(STATUS, status.name())
                .set(CREATED_AT, timestamp)
                .set(UPDATED_AT, timestamp)
                .returningResult(ID)
                .fetchSingle()
                .value1();
    }

    @Override
    public Optional<StaffMember> findById(long id) {
        return dsl.select(ID, USERNAME, FULL_NAME, EMAIL, BRANCH_CODE, STATUS)
                .from(STAFF_MEMBER)
                .where(ID.eq(id))
                .fetchOptional(JooqStaffMemberRepository::toStaffMember);
    }

    @Override
    public Optional<StaffMember> findByIdForUpdate(long id) {
        return dsl.select(ID, USERNAME, FULL_NAME, EMAIL, BRANCH_CODE, STATUS)
                .from(STAFF_MEMBER)
                .where(ID.eq(id))
                .forUpdate()
                .fetchOptional(JooqStaffMemberRepository::toStaffMember);
    }

    @Override
    public boolean existsByUsername(String username) {
        return dsl.fetchExists(STAFF_MEMBER, USERNAME.eq(username));
    }

    @Override
    public Optional<Long> findIdByEmailIgnoringCase(String email) {
        // lower() on both sides, so the check agrees with the unique index on lower(email).
        return dsl.select(ID).from(STAFF_MEMBER).where(lower(EMAIL).eq(lower(val(email)))).fetchOptional(ID);
    }

    @Override
    public void update(long id, String fullName, String email, String branchCode, Instant at) {
        dsl.update(STAFF_MEMBER)
                .set(FULL_NAME, fullName)
                .set(EMAIL, email)
                .set(BRANCH_CODE, branchCode)
                .set(UPDATED_AT, utc(at))
                .where(ID.eq(id))
                .execute();
    }

    @Override
    public StaffPage findPage(Optional<StaffStatus> status, int page, int size) {
        Condition condition = status.map(s -> STATUS.eq(s.name())).orElse(noCondition());
        long total = dsl.fetchCount(STAFF_MEMBER, condition);
        var content = dsl.select(ID, USERNAME, FULL_NAME, EMAIL, BRANCH_CODE, STATUS)
                .from(STAFF_MEMBER)
                .where(condition)
                .orderBy(ID)
                .limit(size)
                .offset((long) page * size)
                .fetch(JooqStaffMemberRepository::toStaffMember);
        return new StaffPage(content, page, size, total);
    }

    /** A transaction-level advisory lock keyed by the transaction's tenant, never by a value passed in. */
    @Override
    public void lockHqOnboarding() {
        dsl.fetch("select pg_advisory_xact_lock(hashtext('staff.hq-onboarding:' || current_tenant_id()))");
    }

    private static StaffMember toStaffMember(Record r) {
        return new StaffMember(
                r.get(ID),
                r.get(USERNAME),
                r.get(FULL_NAME),
                r.get(EMAIL),
                r.get(BRANCH_CODE),
                StaffStatus.valueOf(r.get(STATUS)));
    }

    private static OffsetDateTime utc(Instant at) {
        return OffsetDateTime.ofInstant(at, ZoneOffset.UTC);
    }
}
