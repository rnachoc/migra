package io.github.rnachoc.migra.core.event;

import io.github.rnachoc.migra.core.audit.AuditEntry;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tells other systems what happened in a run. The event is stored in the transaction of the change (transactional
 * outbox) and {@link OutboxPublisher} sends it later, so nobody hears about a change that was rolled back.
 *
 * @author Ignacio Rodriguez Caro
 */
@Service
public class Events {

    /** The topic with every event of the runs. */
    public static final String TOPIC = "migra.runs";

    private final OutboxRepository outbox;
    private final JsonMapper json;

    /** Spring passes the parts. */
    Events(OutboxRepository outbox, JsonMapper json) {
        this.outbox = outbox;
        this.json = json;
    }

    /**
     * Stores an event. It carries the end of the audit log, so that Kafka has a copy of the hashes outside the database
     * and a later cut of the log can be noticed.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(UUID run, String type, Map<String, ?> details, AuditEntry.Head audit) {
        UUID id = UUID.randomUUID();
        Map<String, Object> event = new TreeMap<>(details);
        event.put("id", id);
        event.put("run", run);
        event.put("type", type);
        event.put("audit_seq", audit.seq());
        event.put("audit_hash", audit.hash());
        outbox.insert(new OutboxEvent(id, TOPIC, run.toString(), json.writeValueAsString(event)));
    }
}
