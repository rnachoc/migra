package io.github.rnachoc.migra.core.audit;

import java.util.stream.Stream;

/**
 * One line of the audit log. Its hash covers every other field and the hash of the line before, so a change anywhere
 * breaks every hash after it. {@code audit/verify_audit.py} computes the same hash with its own code.
 *
 * @param seq        position, from 1 and without gaps
 * @param recordedAt time in UTC, as ISO 8601 text
 * @param actor      who did it: the name of an API key, or {@code migra}
 * @param type       what happened, such as {@code GATE_DECISION}
 * @param subject    what it happened to: the run
 * @param payload    the details as JSON in one line. Identifiers, counts and names of rules, never source code
 * @param prevHash   hash of the entry before, or 64 zeros for the first one
 * @param hash       hash of this entry
 * @author Ignacio Rodriguez Caro
 */
public record AuditEntry(long seq, String recordedAt, String actor, String type, String subject, String payload,
        String prevHash, String hash) {

    /** What the first entry has as the hash of the one before. */
    public static final String GENESIS = "0".repeat(64);

    /** Creates the entry that follows another one. */
    static AuditEntry after(Head head, String recordedAt, String actor, String type, String subject, String payload) {
        long seq = head.seq() + 1;
        // Fields are separated by line breaks. A field with one could pass for two.
        if (Stream.of(recordedAt, actor, type, subject, payload).anyMatch(field -> field.indexOf('\n') >= 0)) {
            throw new IllegalArgumentException("a field of the audit log has a line break");
        }
        String hash = Sha256.hex(String.join("\n", head.hash(), Long.toString(seq), recordedAt, actor, type, subject,
                payload));
        return new AuditEntry(seq, recordedAt, actor, type, subject, payload, head.hash(), hash);
    }

    /** Returns the position and the hash, which are enough to check later that nothing before it changed. */
    public Head head() {
        return new Head(seq, hash);
    }

    /**
     * The end of the log at some moment.
     *
     * @param seq  position of the last entry, or 0 for an empty log
     * @param hash its hash
     */
    public record Head(long seq, String hash) {

        /** The end of an empty log. */
        public static final Head EMPTY = new Head(0, GENESIS);
    }
}
