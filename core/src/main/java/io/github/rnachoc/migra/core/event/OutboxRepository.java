package io.github.rnachoc.migra.core.event;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes the table {@code outbox}.
 *
 * @author Ignacio Rodriguez Caro
 */
@Repository
class OutboxRepository {

    private final JdbcClient jdbc;

    /** Spring passes the client. */
    OutboxRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Stores an event that waits. */
    void insert(OutboxEvent event) {
        jdbc.sql("INSERT INTO outbox (id, topic, message_key, payload) VALUES (?, ?, ?, ?)")
                .params(event.id(), event.topic(), event.key(), event.payload()).update();
    }

    /**
     * Returns the oldest events that wait, and locks them until the transaction ends. If another instance has them, the
     * answer is empty: two publishers at the same time could change the order.
     */
    List<OutboxEvent> lockWaiting(int limit) {
        boolean alone = jdbc.sql("SELECT pg_try_advisory_xact_lock(7002)").query(Boolean.class).single();
        return !alone ? List.of() : jdbc.sql("""
                SELECT id, topic, message_key, payload FROM outbox
                WHERE published_at IS NULL ORDER BY position LIMIT ? FOR UPDATE""")
                .param(limit)
                .query((row, number) -> new OutboxEvent(row.getObject("id", UUID.class), row.getString("topic"),
                        row.getString("message_key"), row.getString("payload")))
                .list();
    }

    /** Marks an event as sent. */
    void markPublished(UUID id) {
        jdbc.sql("UPDATE outbox SET published_at = now() WHERE id = ?").param(id).update();
    }
}
