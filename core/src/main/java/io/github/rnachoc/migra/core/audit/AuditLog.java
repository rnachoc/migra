package io.github.rnachoc.migra.core.audit;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * The append-only log of everything that Migra decides (ADR 0015).
 *
 * @author Ignacio Rodriguez Caro
 */
@Service
public class AuditLog {

    private static final int PAGE = 500;

    private final AuditRepository repository;
    private final JsonMapper json;
    private final Clock clock;

    /** Spring passes the parts. */
    AuditLog(AuditRepository repository, JsonMapper json, Clock clock) {
        this.repository = repository;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Appends an entry and returns the new end of the log. It has to run inside the transaction of the change that it
     * describes, so that there is never one without the other.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public AuditEntry.Head append(String actor, String type, String subject, Map<String, ?> details) {
        repository.lockForAppend();
        AuditEntry entry = AuditEntry.after(repository.head(), clock.instant().truncatedTo(ChronoUnit.MICROS).toString(),
                actor, type, subject, json.writeValueAsString(new TreeMap<>(details)));
        repository.insert(entry);
        return entry.head();
    }

    /** Returns one page of the entries about a subject. */
    @Transactional(readOnly = true)
    public List<AuditEntry> find(String subject, long afterSeq) {
        return repository.find(subject, afterSeq, PAGE);
    }
}
