package io.github.rnachoc.migra.core.audit;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads and appends rows of {@code audit_log}. There is no method that changes one, and the table refuses it too.
 *
 * @author Ignacio Rodriguez Caro
 */
@Repository
class AuditRepository {

    private static final long APPEND_LOCK = 7_001;
    private static final String COLUMNS = "seq, recorded_at, actor, type, subject, payload, prev_hash, hash";

    private final JdbcClient jdbc;

    /** Spring passes the client. */
    AuditRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Waits until no other transaction appends. The lock ends with the transaction. */
    void lockForAppend() {
        jdbc.sql("SELECT pg_advisory_xact_lock(?)").param(APPEND_LOCK).query((row, number) -> number).list();
    }

    /** Returns the end of the log. */
    AuditEntry.Head head() {
        return jdbc.sql("SELECT seq, hash FROM audit_log ORDER BY seq DESC LIMIT 1")
                .query((row, number) -> new AuditEntry.Head(row.getLong("seq"), row.getString("hash")))
                .optional().orElse(AuditEntry.Head.EMPTY);
    }

    /** Appends an entry. */
    void insert(AuditEntry entry) {
        jdbc.sql("INSERT INTO audit_log (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
                .params(entry.seq(), entry.recordedAt(), entry.actor(), entry.type(), entry.subject(), entry.payload(),
                        entry.prevHash(), entry.hash())
                .update();
    }

    /** Returns the entries about a subject after a position, oldest first. */
    List<AuditEntry> find(String subject, long afterSeq, int limit) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM audit_log WHERE subject = ? AND seq > ? ORDER BY seq LIMIT ?")
                .params(subject, afterSeq, limit)
                .query((row, number) -> new AuditEntry(row.getLong("seq"), row.getString("recorded_at"),
                        row.getString("actor"), row.getString("type"), row.getString("subject"),
                        row.getString("payload"), row.getString("prev_hash"), row.getString("hash")))
                .list();
    }
}
