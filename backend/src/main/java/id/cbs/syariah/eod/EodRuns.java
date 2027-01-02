package id.cbs.syariah.eod;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.SQLDataType;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The {@code eod_run} table, of the current tenant only (row-level security). */
@Repository
class EodRuns {

    private static final Table<Record> EOD_RUN = table("eod_run");
    private static final Field<Long> ID = field("id", Long.class);
    private static final Field<LocalDate> BUSINESS_DATE = field("business_date", LocalDate.class);
    private static final Field<LocalDate> NEXT_BUSINESS_DATE = field("next_business_date", LocalDate.class);
    private static final Field<String> STATUS = field("status", String.class);
    private static final Field<OffsetDateTime> STARTED_AT = field("started_at", OffsetDateTime.class);
    private static final Field<OffsetDateTime> ENDED_AT = field("ended_at", OffsetDateTime.class);
    private static final Field<Long> APPROVAL_REQUEST_ID = field("approval_request_id", Long.class);
    private static final Field<String> FAILURE_CODE = field("failure_code", String.class);
    private static final Field<JSONB> MISMATCHES = field("mismatches", SQLDataType.JSONB);
    private static final List<Field<?>> COLUMNS = List.of(ID, BUSINESS_DATE, NEXT_BUSINESS_DATE, STATUS, STARTED_AT, ENDED_AT,
            APPROVAL_REQUEST_ID, FAILURE_CODE, MISMATCHES);

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<List<Mismatch>> MISMATCH_LIST = new TypeReference<>() {};

    private final DSLContext dsl;

    EodRuns(DSLContext dsl) {
        this.dsl = dsl;
    }

    long insert(LocalDate businessDate, LocalDate nextBusinessDate, long approvalRequestId, Instant startedAt) {
        return dsl.insertInto(EOD_RUN)
                .set(BUSINESS_DATE, businessDate)
                .set(NEXT_BUSINESS_DATE, nextBusinessDate)
                .set(STATUS, EodStatus.RUNNING.name())
                .set(STARTED_AT, utc(startedAt))
                .set(APPROVAL_REQUEST_ID, approvalRequestId)
                .returningResult(ID)
                .fetchSingle(ID);
    }

    /** The run stored as RUNNING, whether or not it still works. */
    Optional<EodRun> findRunning() {
        return dsl.select(COLUMNS).from(EOD_RUN).where(STATUS.eq(EodStatus.RUNNING.name())).fetchOptional(EodRuns::toRun);
    }

    /** Locks the run until the transaction ends, and says whether it is still RUNNING: a replaced run is not. */
    boolean lockIfRunning(long id) {
        return dsl.select(ID).from(EOD_RUN).where(ID.eq(id)).and(STATUS.eq(EodStatus.RUNNING.name())).forUpdate()
                .fetchOptional().isPresent();
    }

    void end(long id, EodStatus status, Instant at, String failureCode, List<Mismatch> mismatches) {
        dsl.update(EOD_RUN)
                .set(STATUS, status.name())
                .set(ENDED_AT, utc(at))
                .set(FAILURE_CODE, failureCode)
                .set(MISMATCHES, mismatches.isEmpty() ? null : JSONB.valueOf(JSON.writeValueAsString(mismatches)))
                .where(ID.eq(id))
                .execute();
    }

    EodRun find(long id) {
        return dsl.select(COLUMNS).from(EOD_RUN).where(ID.eq(id)).fetchSingle(EodRuns::toRun);
    }

    Optional<EodRun> findLatest() {
        return dsl.select(COLUMNS).from(EOD_RUN).orderBy(ID.desc()).limit(1).fetchOptional(EodRuns::toRun);
    }

    EodRunPage findPage(int page, int size) {
        long total = dsl.fetchCount(EOD_RUN);
        var content = dsl.select(COLUMNS).from(EOD_RUN).orderBy(ID.desc()).limit(size).offset((long) page * size)
                .fetch(EodRuns::toRun);
        return new EodRunPage(content, page, size, total);
    }

    private static EodRun toRun(Record r) {
        var mismatches = r.get(MISMATCHES);
        return new EodRun(r.get(ID), r.get(BUSINESS_DATE), r.get(NEXT_BUSINESS_DATE), EodStatus.valueOf(r.get(STATUS)),
                r.get(STARTED_AT).toInstant(), r.get(ENDED_AT) == null ? null : r.get(ENDED_AT).toInstant(),
                r.get(APPROVAL_REQUEST_ID), r.get(FAILURE_CODE),
                mismatches == null ? List.of() : JSON.readValue(mismatches.data(), MISMATCH_LIST));
    }

    private static OffsetDateTime utc(Instant at) {
        return OffsetDateTime.ofInstant(at, ZoneOffset.UTC);
    }
}
