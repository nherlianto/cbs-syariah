package id.cbs.syariah.approval;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.table;

import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.SQLDataType;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The {@code approval_request} and {@code approval_setting} tables, of the current tenant only (row-level security). */
@Repository
class JooqApprovalRequests {

    private static final Table<Record> APPROVAL_REQUEST = table("approval_request");
    private static final Field<Long> ID = field("id", Long.class);
    private static final Field<String> KIND = field("kind", String.class);
    private static final Field<String> SUBJECT_TYPE = field("subject_type", String.class);
    private static final Field<String> SUBJECT_ID = field("subject_id", String.class);
    private static final Field<String> ABOUT_USERNAME = field("about_username", String.class);
    private static final Field<String> BRANCH_CODE = field("branch_code", String.class);
    private static final Field<String> MAKER = field("maker", String.class);
    private static final Field<String> MAKER_BRANCH_CODE = field("maker_branch_code", String.class);
    private static final Field<JSONB> BEFORE = field("before", SQLDataType.JSONB);
    private static final Field<JSONB> AFTER = field("after", SQLDataType.JSONB);
    private static final Field<OffsetDateTime> MADE_AT = field("made_at", OffsetDateTime.class);
    private static final Field<LocalDate> BUSINESS_DATE = field("business_date", LocalDate.class);
    private static final Field<LocalDate> LAST_DECISION_DATE = field("last_decision_date", LocalDate.class);
    private static final Field<String> STATUS = field("status", String.class);
    private static final Field<String> DECIDED_BY = field("decided_by", String.class);
    private static final Field<OffsetDateTime> DECIDED_AT = field("decided_at", OffsetDateTime.class);
    private static final Field<String> REASON = field("reason", String.class);
    private static final Field<String> LAST_ERROR = field("last_error", String.class);
    private static final Field<OffsetDateTime> LAST_ERROR_AT = field("last_error_at", OffsetDateTime.class);

    private static final List<Field<?>> COLUMNS = List.of(ID, KIND, SUBJECT_TYPE, SUBJECT_ID, ABOUT_USERNAME, BRANCH_CODE, MAKER,
            BEFORE, AFTER, MADE_AT, BUSINESS_DATE, LAST_DECISION_DATE, STATUS, DECIDED_BY, DECIDED_AT, REASON, LAST_ERROR, LAST_ERROR_AT);

    private static final Field<Integer> EXPIRY_BUSINESS_DAYS = field("expiry_business_days", Integer.class);

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Object>> VALUES = new TypeReference<>() {};

    private final DSLContext dsl;

    JooqApprovalRequests(DSLContext dsl) {
        this.dsl = dsl;
    }

    /** The tenant's own setting, if it has one. */
    Optional<Integer> findExpiryBusinessDays() {
        return dsl.select(EXPIRY_BUSINESS_DAYS).from(table("approval_setting")).fetchOptional(EXPIRY_BUSINESS_DAYS);
    }

    /**
     * Inserts a Pending request and returns its id, or nothing when the subject already has one. A violated
     * unique key would make PostgreSQL write the subject to its own log, and that may be a customer's NIK.
     */
    Optional<Long> insert(NewApprovalRequest request, StaffUser maker, Instant at, LocalDate businessDate, LocalDate lastDecisionDate) {
        return dsl.insertInto(APPROVAL_REQUEST)
                .set(KIND, request.kind())
                .set(SUBJECT_TYPE, request.subjectType())
                .set(SUBJECT_ID, request.subjectId())
                .set(ABOUT_USERNAME, request.aboutUsername())
                .set(BRANCH_CODE, request.branchCode())
                .set(MAKER, maker.username())
                .set(MAKER_BRANCH_CODE, maker.branchCode())
                .set(BEFORE, json(request.before()))
                .set(AFTER, json(request.after()))
                .set(MADE_AT, utc(at))
                .set(BUSINESS_DATE, businessDate)
                .set(LAST_DECISION_DATE, lastDecisionDate)
                .set(STATUS, ApprovalStatus.PENDING.name())
                .onConflictDoNothing()
                .returningResult(ID)
                .fetchOptional(ID);
    }

    /** The request, locked until the transaction ends; empty when its branch is closed to the staff member. */
    Optional<StoredRequest> lock(long id, StaffUser staff) {
        return dsl.select(COLUMNS).from(APPROVAL_REQUEST).where(ID.eq(id)).and(inBranchOpenTo(staff)).forUpdate()
                .fetchOptional(JooqApprovalRequests::toStoredRequest);
    }

    /** The subject's Pending request, locked until the transaction ends. */
    Optional<StoredRequest> lockPending(String subjectType, String subjectId) {
        return dsl.select(COLUMNS).from(APPROVAL_REQUEST)
                .where(SUBJECT_TYPE.eq(subjectType)).and(SUBJECT_ID.eq(subjectId)).and(STATUS.eq(ApprovalStatus.PENDING.name()))
                .forUpdate()
                .fetchOptional(JooqApprovalRequests::toStoredRequest);
    }

    /** Overdue Pending requests the staff member can see, locked, leaving out any that another transaction holds. */
    List<StoredRequest> lockOverdueVisibleTo(StaffUser staff, List<String> checkableKinds, LocalDate businessDate) {
        return lockOverdue(visibleTo(staff, checkableKinds), businessDate);
    }

    /** Every overdue Pending request of the tenant, locked, leaving out any that another transaction holds. */
    List<StoredRequest> lockOverdue(LocalDate businessDate) {
        return lockOverdue(noCondition(), businessDate);
    }

    private List<StoredRequest> lockOverdue(Condition condition, LocalDate businessDate) {
        return dsl.select(COLUMNS).from(APPROVAL_REQUEST)
                .where(condition)
                .and(STATUS.eq(ApprovalStatus.PENDING.name())).and(LAST_DECISION_DATE.lt(businessDate))
                .orderBy(ID)
                .forUpdate().skipLocked()
                .fetch(JooqApprovalRequests::toStoredRequest);
    }

    ApprovalPage findPageVisibleTo(StaffUser staff, List<String> checkableKinds, Optional<ApprovalList> list,
            Optional<ApprovalStatus> status, int page, int size) {
        // Narrows what is visible, and never replaces it.
        var condition = visibleTo(staff, checkableKinds);
        if (list.isPresent()) {
            condition = condition.and(switch (list.get()) {
                case TO_CHECK -> MAKER.ne(staff.username());
                case MADE_BY_ME -> MAKER.eq(staff.username());
            });
        }
        if (status.isPresent()) {
            condition = condition.and(STATUS.eq(status.get().name()));
        }
        long total = dsl.fetchCount(APPROVAL_REQUEST, condition);
        var content = dsl.select(COLUMNS).from(APPROVAL_REQUEST)
                .where(condition)
                .orderBy(ID.desc())
                .limit(size)
                .offset((long) page * size)
                .fetch(r -> ApprovalView.of(toStoredRequest(r)));
        return new ApprovalPage(content, page, size, total);
    }

    /**
     * What a staff member may see: what they made, and the kinds they may check except requests about
     * themselves; and of those, none that is limited to a branch closed to them.
     */
    private static Condition visibleTo(StaffUser staff, List<String> checkableKinds) {
        return inBranchOpenTo(staff).and(MAKER.eq(staff.username())
                .or(KIND.in(checkableKinds).and(ABOUT_USERNAME.isDistinctFrom(staff.username()))));
    }

    /**
     * The branch rule of {@link StaffUser#canAccessBranch}, for every kind, the maker included. Listing,
     * expiring and deciding all go through it, so no handler can forget it.
     */
    private static Condition inBranchOpenTo(StaffUser staff) {
        return staff.hasRole(StaffRole.HQ) ? noCondition() : BRANCH_CODE.isNull().or(BRANCH_CODE.eq(staff.branchCode()));
    }

    /** Gives a Pending request, whose row is locked, its final status, and returns it. */
    StoredRequest decide(long id, ApprovalStatus status, String decidedBy, Instant at, String reason) {
        return dsl.update(APPROVAL_REQUEST)
                .set(STATUS, status.name())
                .set(DECIDED_BY, decidedBy)
                .set(DECIDED_AT, utc(at))
                .set(REASON, reason)
                .where(ID.eq(id))
                .returningResult(COLUMNS)
                .fetchSingle(JooqApprovalRequests::toStoredRequest);
    }

    void recordError(long id, String errorCode, Instant at) {
        dsl.update(APPROVAL_REQUEST).set(LAST_ERROR, errorCode).set(LAST_ERROR_AT, utc(at)).where(ID.eq(id)).execute();
    }

    private static StoredRequest toStoredRequest(Record r) {
        return new StoredRequest(r.get(ID), r.get(KIND), r.get(SUBJECT_TYPE), r.get(SUBJECT_ID), r.get(ABOUT_USERNAME),
                r.get(BRANCH_CODE), r.get(MAKER), values(r.get(BEFORE)), values(r.get(AFTER)), instant(r.get(MADE_AT)),
                r.get(BUSINESS_DATE), r.get(LAST_DECISION_DATE), ApprovalStatus.valueOf(r.get(STATUS)), r.get(DECIDED_BY),
                instant(r.get(DECIDED_AT)), r.get(REASON), r.get(LAST_ERROR), instant(r.get(LAST_ERROR_AT)));
    }

    private static JSONB json(Map<String, Object> values) {
        return values == null ? null : JSONB.valueOf(JSON.writeValueAsString(values));
    }

    private static Map<String, Object> values(JSONB json) {
        return json == null ? null : JSON.readValue(json.data(), VALUES);
    }

    private static OffsetDateTime utc(Instant at) {
        return OffsetDateTime.ofInstant(at, ZoneOffset.UTC);
    }

    private static Instant instant(OffsetDateTime at) {
        return at == null ? null : at.toInstant();
    }
}
