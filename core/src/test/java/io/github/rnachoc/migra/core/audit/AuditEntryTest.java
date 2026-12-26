package io.github.rnachoc.migra.core.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

/**
 * The hash of an entry, with fixed values that {@code audit/tests/test_verify_audit.py} also has.
 *
 * @author Ignacio Rodriguez Caro
 */
class AuditEntryTest {

    private static final String TIME = "2026-12-26T10:00:00.000001Z";

    /** Two entries in a row. If the first hash changes, no old log can be verified any more. */
    @Test
    void chainsEntries() {
        AuditEntry first = AuditEntry.after(AuditEntry.Head.EMPTY, TIME, "ops", "RUN_STARTED", "run-1", "{\"a\":\"ñ\"}");
        AuditEntry second = AuditEntry.after(first.head(), TIME, "migra", "RUN_FINISHED", "run-1", "{}");

        assertThat(first.seq()).isEqualTo(1);
        assertThat(first.prevHash()).isEqualTo(AuditEntry.GENESIS);
        assertThat(first.hash()).isEqualTo("96760a268b5e28123a8a6eac5a102b7191cc5f10df386f431f9d07f94bedf5b6");
        assertThat(second.seq()).isEqualTo(2);
        assertThat(second.prevHash()).isEqualTo(first.hash());
        assertThat(second.hash()).isEqualTo("7c2ba7f2a515709d3d3f12aaa2b8dde3bdc5017850cf06dc5a323e24ce518ea2");
    }

    /** With a line break inside a field, two different entries could have the same hash. */
    @Test
    void refusesLineBreaks() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AuditEntry.after(AuditEntry.Head.EMPTY, TIME, "a\nb", "T", "s", "{}"));
    }
}
