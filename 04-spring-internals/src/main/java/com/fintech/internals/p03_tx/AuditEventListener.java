package com.fintech.internals.p03_tx;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class AuditEventListener {
    public final List<String> afterCommit = new CopyOnWriteArrayList<>();
    public final List<String> immediate = new CopyOnWriteArrayList<>();

    /** Fires only if the surrounding transaction commits. Use for "send email / publish to Kafka after save". */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCommit(AuditCommittedEvent e) {
        afterCommit.add(e.msg());
    }

    /** Fires synchronously at publish time, inside the transaction, whether or not it later rolls back. */
    @EventListener
    public void onPublish(AuditCommittedEvent e) {
        immediate.add(e.msg());
    }

    public void reset() {
        afterCommit.clear();
        immediate.clear();
    }
}
