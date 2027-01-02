package id.cbs.syariah.audit;

import id.cbs.syariah.security.SystemActor;
import java.util.Optional;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saves every published {@link AuditableAction}. It listens synchronously, on the publisher's thread
 * and inside the publisher's transaction, which it requires: the record commits or rolls back with
 * the action, and an exception here propagates to the publisher and fails the action. This is
 * deliberately not an after-commit or asynchronous listener, which could lose the record.
 */
@Component
class AuditRecordWriter {

    private final JooqAuditRecords records;

    AuditRecordWriter(JooqAuditRecords records) {
        this.records = records;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(AuditableAction action) {
        if (action.actorKind() == AuditableAction.ActorKind.SYSTEM
                && !SystemActor.find().map(SystemActor::name).equals(Optional.of(action.username()))) {
            throw new IllegalStateException("Only " + action.username() + " itself can be recorded as the one who acted");
        }
        records.insert(action);
    }
}
