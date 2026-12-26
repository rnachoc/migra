package io.github.rnachoc.migra.core.run;

import java.time.Instant;
import java.util.UUID;

/**
 * One migration of one application.
 *
 * @param id         identity, also of its Temporal workflow
 * @param target     name of the application
 * @param status     where it is
 * @param startedBy  name of the API key that started it
 * @param createdAt  when it started
 * @param finishedAt when it ended, or null
 * @author Ignacio Rodriguez Caro
 */
public record Run(UUID id, String target, RunStatus status, String startedBy, Instant createdAt, Instant finishedAt) {
}
