package io.github.rnachoc.migra.core.event;

import java.util.UUID;

/**
 * A message for Kafka that is stored first.
 *
 * @param id      identity of the event. A consumer can see an event twice and uses this to notice
 * @param topic   where it goes
 * @param key     the run, so that Kafka keeps the order of its events
 * @param payload JSON
 * @author Ignacio Rodriguez Caro
 */
record OutboxEvent(UUID id, String topic, String key, String payload) {
}
