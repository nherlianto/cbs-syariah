package id.cbs.syariah.audit;

import id.cbs.syariah.security.SystemActor;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

/**
 * An action to be written to the audit log, published as an application event by the module
 * that performed it, inside the transaction of that action. The audit module saves it in that same
 * transaction, so if the audit write fails the action fails, and if the action rolls back so does
 * its record. Publishing outside a transaction fails.
 *
 * <p>{@code before} and {@code after} are copied, and the value of any key that names a secret
 * (password, token, secret, credential, API or private key, PIN, OTP, CVV) is replaced with
 * {@value #REDACTED}, at any depth. That is a safety net: never put a secret into them under any name,
 * since an audit record can never be changed. Values may be maps, lists, strings, finite numbers,
 * booleans, dates and times, enums, UUIDs and {@code Money}, which is recorded as its exact amount in
 * text (e.g. {@code "1500.00"}); anything else is refused.
 *
 * @param action what happened, e.g. {@code STAFF_MEMBER_CREATED}
 * @param subjectType the kind of record acted on, e.g. {@code STAFF_MEMBER}
 * @param subjectId the record's id, or {@code null} for actions on many records such as a listing
 * @param tenantId the tenant the staff member who acted belongs to; it must be the transaction's
 *     tenant, or row-level security rejects the record and with it the action
 * @param username the staff member who acted, the Platform Operator who onboarded the tenant, or the name
 *     of the {@link SystemActor}
 * @param branchCode that staff member's branch; {@code null} exactly when no staff member acted
 * @param businessDate that tenant's business date when it happened
 * @param occurredAt the wall-clock time when it happened
 * @param before the subject's relevant fields before a change, or {@code null} where nothing changed
 *     or nothing existed before
 * @param after the subject's relevant fields after a change, the criteria of a search, or {@code null}
 * @param approvalRequestId the Approval Request (ADR 0011) whose approval applied this action, or that
 *     this action made, decided or expired; {@code null} when there is none
 * @param actorKind who acted: a staff member of the tenant, a Platform Operator onboarding it, or the system
 */
public record AuditableAction(
        String action,
        String subjectType,
        String subjectId,
        String tenantId,
        String username,
        String branchCode,
        LocalDate businessDate,
        Instant occurredAt,
        Map<String, Object> before,
        Map<String, Object> after,
        Long approvalRequestId,
        ActorKind actorKind) {

    /** What a secret's value is replaced with. */
    public static final String REDACTED = "[REDACTED]";

    /** Who acted. Only a staff member's action has a branch. */
    public enum ActorKind {
        STAFF,
        PLATFORM_OPERATOR,
        SYSTEM
    }

    public AuditableAction {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(subjectType, "subjectType");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(actorKind, "actorKind");
        if (actorKind == ActorKind.STAFF) {
            Objects.requireNonNull(branchCode, "branchCode");
        } else if (branchCode != null) {
            throw new IllegalArgumentException("Only a staff member's action has a branch");
        }
        Objects.requireNonNull(businessDate, "businessDate");
        Objects.requireNonNull(occurredAt, "occurredAt");
        before = Redaction.redacted(before);
        after = Redaction.redacted(after);
    }

    /** A staff member's action, which always carries their branch. */
    public AuditableAction(String action, String subjectType, String subjectId, String tenantId, String username,
            String branchCode, LocalDate businessDate, Instant occurredAt, Map<String, Object> before,
            Map<String, Object> after, Long approvalRequestId) {
        this(action, subjectType, subjectId, tenantId, username, branchCode, businessDate, occurredAt, before, after,
                approvalRequestId, ActorKind.STAFF);
    }

    /** A Platform Operator's action inside the tenant they are onboarding, which has no branch. */
    public static AuditableAction byPlatformOperator(String action, String subjectType, String subjectId,
            String tenantId, String username, LocalDate businessDate, Instant occurredAt, Map<String, Object> before,
            Map<String, Object> after) {
        return new AuditableAction(action, subjectType, subjectId, tenantId, username, null, businessDate, occurredAt,
                before, after, null, ActorKind.PLATFORM_OPERATOR);
    }

    /** The action of a process with no staff member, such as EOD, which has no branch (issue #21). */
    public static AuditableAction bySystem(SystemActor actor, String action, String subjectType, String subjectId,
            String tenantId, LocalDate businessDate, Instant occurredAt, Map<String, Object> after, Long approvalRequestId) {
        return new AuditableAction(action, subjectType, subjectId, tenantId, actor.name(), null, businessDate, occurredAt,
                null, after, approvalRequestId, ActorKind.SYSTEM);
    }

    /** Leaves out the values and the subject, which may be customer data. */
    @Override
    public String toString() {
        return "AuditableAction[action=" + action + "]";
    }
}
