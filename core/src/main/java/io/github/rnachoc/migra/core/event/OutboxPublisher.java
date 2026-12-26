package io.github.rnachoc.migra.core.event;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sends the stored events to Kafka, one after the other. If Kafka does not answer, the event stays and the next round
 * tries again. An event can arrive twice, and never not at all.
 *
 * @author Ignacio Rodriguez Caro
 */
@Component
class OutboxPublisher {

    private static final Logger LOG = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int BATCH = 50;
    private static final int SEND_SECONDS = 10;

    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;

    /** Spring passes the parts. */
    OutboxPublisher(OutboxRepository outbox, KafkaTemplate<String, String> kafka) {
        this.outbox = outbox;
        this.kafka = kafka;
    }

    /** Sends one batch. It stops at the first event that fails, because the ones after it must not overtake it. */
    @Scheduled(fixedDelayString = "${migra.outbox.delay:500ms}")
    @Transactional
    public void publishWaiting() {
        List<OutboxEvent> events = outbox.lockWaiting(BATCH);
        for (OutboxEvent event : events) {
            if (!send(event)) {
                return;
            }
            outbox.markPublished(event.id());
        }
    }

    /** Sends an event and waits for the answer of Kafka. */
    private boolean send(OutboxEvent event) {
        try {
            kafka.send(event.topic(), event.key(), event.payload()).get(SEND_SECONDS, TimeUnit.SECONDS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            LOG.warn("Kafka did not take event {}: {}", event.id(), e.getClass().getSimpleName());
            return false;
        }
    }
}
