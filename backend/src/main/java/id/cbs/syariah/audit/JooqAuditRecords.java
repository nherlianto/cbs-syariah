package id.cbs.syariah.audit;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.table;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.SQLDataType;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@code audit_record} table. It only inserts and reads: the table is append-only, and the
 * application's role has no UPDATE or DELETE grant on it.
 */
@Repository
class JooqAuditRecords {

    private static final Table<Record> AUDIT_RECORD = table("audit_record");
    private static final Field<String> TENANT_ID = field("tenant_id", String.class);
    private static final Field<Long> ID = field("id", Long.class);
    private static final Field<String> USERNAME = field("username", String.class);
    private static final Field<String> BRANCH_CODE = field("branch_code", String.class);
    private static final Field<String> ACTOR_KIND = field("actor_kind", String.class);
    private static final Field<LocalDate> BUSINESS_DATE = field("business_date", LocalDate.class);
    private static final Field<OffsetDateTime> OCCURRED_AT = field("occurred_at", OffsetDateTime.class);
    private static final Field<String> ACTION = field("action", String.class);
    private static final Field<String> SUBJECT_TYPE = field("subject_type", String.class);
    private static final Field<String> SUBJECT_ID = field("subject_id", String.class);
    private static final Field<JSONB> BEFORE = field("before", SQLDataType.JSONB);
    private static final Field<JSONB> AFTER = field("after", SQLDataType.JSONB);
    private static final Field<Long> APPROVAL_REQUEST_ID = field("approval_request_id", Long.class);

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final DSLContext dsl;

    JooqAuditRecords(DSLContext dsl) {
        this.dsl = dsl;
    }

    /**
     * Inserts the action with its own tenant id; row-level security rejects it unless that is the
     * transaction's tenant.
     */
    void insert(AuditableAction action) {
        dsl.insertInto(AUDIT_RECORD)
                .set(TENANT_ID, action.tenantId())
                .set(USERNAME, action.username())
                .set(ACTOR_KIND, action.actorKind().name())
                .set(BRANCH_CODE, action.branchCode())
                .set(BUSINESS_DATE, action.businessDate())
                .set(OCCURRED_AT, OffsetDateTime.ofInstant(action.occurredAt(), ZoneOffset.UTC))
                .set(ACTION, action.action())
                .set(SUBJECT_TYPE, action.subjectType())
                .set(SUBJECT_ID, action.subjectId())
                .set(BEFORE, json(action.before()))
                .set(AFTER, json(action.after()))
                .set(APPROVAL_REQUEST_ID, action.approvalRequestId())
                .execute();
    }

    /** A page of the current tenant's records matching the query, newest first. */
    AuditPage findPage(AuditQuery query, int page, int size) {
        Condition condition = noCondition();
        if (query.subjectType() != null) {
            condition = condition.and(SUBJECT_TYPE.eq(query.subjectType()));
        }
        if (query.subjectId() != null) {
            condition = condition.and(SUBJECT_ID.eq(query.subjectId()));
        }
        if (query.from() != null) {
            condition = condition.and(BUSINESS_DATE.ge(query.from()));
        }
        if (query.to() != null) {
            condition = condition.and(BUSINESS_DATE.le(query.to()));
        }
        long total = dsl.fetchCount(AUDIT_RECORD, condition);
        var content = dsl.select(ID, TENANT_ID, USERNAME, ACTOR_KIND, BRANCH_CODE, BUSINESS_DATE, OCCURRED_AT, ACTION, SUBJECT_TYPE,
                        SUBJECT_ID, BEFORE, AFTER, APPROVAL_REQUEST_ID)
                .from(AUDIT_RECORD)
                .where(condition)
                .orderBy(OCCURRED_AT.desc(), ID.desc())
                .limit(size)
                .offset((long) page * size)
                .fetch(JooqAuditRecords::toAuditRecord);
        return new AuditPage(content, page, size, total);
    }

    private static AuditRecord toAuditRecord(Record r) {
        return new AuditRecord(
                r.get(ID),
                r.get(TENANT_ID),
                r.get(USERNAME),
                r.get(ACTOR_KIND),
                r.get(BRANCH_CODE),
                r.get(BUSINESS_DATE),
                r.get(OCCURRED_AT).toInstant(),
                r.get(ACTION),
                r.get(SUBJECT_TYPE),
                r.get(SUBJECT_ID),
                data(r.get(BEFORE)),
                data(r.get(AFTER)),
                r.get(APPROVAL_REQUEST_ID));
    }

    private static JSONB json(Map<String, Object> values) {
        return values == null ? null : JSONB.valueOf(JSON.writeValueAsString(values));
    }

    private static String data(JSONB json) {
        return json == null ? null : json.data();
    }
}
